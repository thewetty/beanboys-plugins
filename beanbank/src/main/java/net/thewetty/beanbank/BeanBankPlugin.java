package net.thewetty.beanbank;

import io.papermc.paper.advancement.AdvancementDisplay;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.text.PaperComponents;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class BeanBankPlugin extends JavaPlugin implements Listener {

    static final Component TAG = Component.text("● ", NamedTextColor.GOLD);

    /** What an online player did today. The money in "unsaved" is written once a minute and when they leave. */
    private static final class Today {
        String day;
        int minutes;
        int kills;
        boolean bonus;
        long unsaved;
        boolean dirty;
        float yaw;
        float pitch;
    }

    private Bank bank;
    private Handover handover;
    private Trades trades;
    private Market market;
    private YamlConfiguration landConfig;
    private YamlConfiguration nobleConfig;
    private Land land;
    private Homes homes;
    private Diamonds diamonds;
    private Wars wars;
    private Nobles nobles;
    private Commands commands;
    private final Map<UUID, Today> today = new HashMap<>();
    /** Clan names for the chat, which runs on another thread. */
    private final Map<UUID, String> clanNames = new ConcurrentHashMap<>();

    // ---- start and stop ------------------------------------------------

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            bank = new Bank(getDataFolder().toPath().resolve("bank.db"));
        } catch (SQLException e) {
            // Never start over with an empty bank by itself.
            getLogger().severe("bank.db can't be opened, so BeanBank is off and has changed nothing: " + e.getMessage()
                    + ". Copies from earlier days are in plugins/BeanBank/backups.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        backup();
        handover = new Handover(this);
        trades = new Trades(this);
        market = new Market(this);
        loadLand();
        LandBook book;
        try {
            book = new LandBook(bank);
            land = new Land(this, book);
            homes = new Homes(this, book, land);
            diamonds = new Diamonds(this, book);
            wars = new Wars(this, book, land);
            nobles = new Nobles(this);
        } catch (BankException e) {
            report(e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        commands = new Commands(this, trades, market);
        for (String name : List.of("bank", "pay", "clan", "cc", "trade", "market", "land", "home", "exchange", "vault", "war", "donate", "noble")) {
            getCommand(name).setExecutor(commands);
            getCommand(name).setTabCompleter(commands);
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(trades, this);
        getServer().getPluginManager().registerEvents(handover, this);
        getServer().getPluginManager().registerEvents(market, this);
        getServer().getPluginManager().registerEvents(new Guard(this, land, book), this);
        getServer().getPluginManager().registerEvents(homes, this);
        getServer().getPluginManager().registerEvents(diamonds, this);
        getServer().getPluginManager().registerEvents(wars, this);
        getServer().getPluginManager().registerEvents(nobles, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                wars.tick();
                nobles.tick();
            } catch (BankException e) {
                report(e);
            }
        }, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, this::minute, 1200L, 1200L);
        getServer().getScheduler().runTaskTimer(this, this::backup, 72_000L, 72_000L);
    }

    @Override
    public void onDisable() {
        if (bank == null) {
            return;
        }
        if (trades != null) {
            trades.cancelAll();
        }
        if (market != null) {
            market.closeAll();
        }
        if (wars != null) {
            wars.hideBars();
        }
        if (nobles != null) {
            nobles.off();
        }
        for (UUID u : List.copyOf(today.keySet())) {
            flush(u);
        }
        try {
            bank.close();
        } catch (SQLException e) {
            report(new BankException(e.getMessage(), e));
        }
    }

    Bank bank() {
        return bank;
    }

    Handover handover() {
        return handover;
    }

    void loadLand() {
        landConfig = read("land.yml", landConfig);
        nobleConfig = read("noble.yml", nobleConfig);
    }

    /** A settings file, with this version's own values for anything missing in it. A broken file keeps the last good one. */
    private YamlConfiguration read(String name, YamlConfiguration before) {
        File f = new File(getDataFolder(), name);
        if (!f.exists()) {
            saveResource(name, false);
        }
        YamlConfiguration ours = YamlConfiguration.loadConfiguration(new InputStreamReader(getResource(name), StandardCharsets.UTF_8));
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(f);
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            getLogger().severe(name + " can't be read, so " + (before == null ? "the normal settings" : "the settings from before") + " are used: " + e.getMessage());
            y = before == null ? ours : before;
        }
        y.setDefaults(ours);
        return y;
    }

    YamlConfiguration noble() {
        return nobleConfig;
    }

    Nobles nobles() {
        return nobles;
    }

    YamlConfiguration land() {
        return landConfig;
    }

    Land plots() {
        return land;
    }

    Homes homes() {
        return homes;
    }

    Diamonds diamonds() {
        return diamonds;
    }

    Commands commands() {
        return commands;
    }

    Wars wars() {
        return wars;
    }

    private void backup() {
        try {
            bank.backup(getDataFolder().toPath().resolve("backups"), day());
        } catch (IOException | BankException e) {
            getLogger().log(Level.WARNING, "Could not copy the bank file for today", e);
        }
    }

    void report(BankException e) {
        getLogger().log(Level.SEVERE, "The bank file has a problem. The last change was not made", e);
    }

    // ---- joining and leaving -------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        try {
            boolean isNew = !bank.hasAccount(p.getUniqueId());
            bank.meet(p.getUniqueId(), p.getName(), Math.max(0, getConfig().getLong("starting-money")));
            refreshClan(p.getUniqueId());
            // First of all, before the player can touch anything.
            handover.recover(p, false);
            Today t = load(p);
            today.put(p.getUniqueId(), t);
            long bonus = giveBonus(p, t);
            getServer().getScheduler().runTaskLater(this, () -> greet(p, isNew, bonus), 60L);
        } catch (BankException x) {
            report(x);
        }
    }

    private void greet(Player p, boolean isNew, long bonus) {
        if (!p.isOnline()) {
            return;
        }
        try {
            List<Bank.Entry> news = bank.unseen(p.getUniqueId());
            bank.markSeen(p.getUniqueId());
            if (isNew) {
                tell(p, "This server has its own money now. You have " + money(balance(p)) + ".");
                tell(p, "/bank shows your money, /pay sends it, /trade swaps items, " + (market.isOpen() ? "/market is the shop, " : "") + "and /clan starts a team with a shared vault.");
            } else if (bonus > 0) {
                tell(p, "Welcome back! " + money(bonus) + " for joining today. You have " + money(balance(p)) + ".");
            }
            for (Bank.Entry n : news.subList(Math.max(0, news.size() - 5), news.size())) {
                tell(p, "While you were away: " + signed(n.delta()) + ", " + n.note() + ".");
            }
            if (news.size() > 5) {
                tell(p, "There is more. Type /bank to see it.");
            }
            for (Bank.Clan c : bank.invites(p.getUniqueId())) {
                tell(p, "The clan " + c.name() + " invited you. Type /clan join " + c.name() + " to join.");
            }
        } catch (BankException x) {
            report(x);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        flush(u);
        today.remove(u);
        clanNames.remove(u);
        try {
            bank.markSeen(u);
        } catch (BankException x) {
            report(x);
        }
    }

    // ---- earning -------------------------------------------------------

    String day() {
        try {
            return LocalDate.now(ZoneId.of(getConfig().getString("earn.time-zone", "America/New_York"))).toString();
        } catch (DateTimeException e) {
            return LocalDate.now(ZoneId.of("America/New_York")).toString();
        }
    }

    private Today load(Player p) {
        Today t = new Today();
        t.day = day();
        Bank.Day d = bank.day(p.getUniqueId(), t.day);
        t.minutes = d.minutes();
        t.kills = d.kills();
        t.bonus = d.bonus();
        t.yaw = p.getLocation().getYaw();
        t.pitch = p.getLocation().getPitch();
        return t;
    }

    private long giveBonus(Player p, Today t) {
        long bonus = Math.max(0, getConfig().getLong("earn.daily-bonus"));
        if (t.bonus || bonus == 0) {
            return 0;
        }
        t.bonus = true;
        t.unsaved += bonus;
        t.dirty = true;
        flush(p.getUniqueId());
        return bonus;
    }

    static boolean plays(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    private void minute() {
        String day = day();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Today t = today.get(p.getUniqueId());
            if (t == null) {
                continue;
            }
            // Water streams and minecarts move a player who is away, but only a person looks around.
            Location at = p.getLocation();
            boolean active = at.getYaw() != t.yaw || at.getPitch() != t.pitch;
            t.yaw = at.getYaw();
            t.pitch = at.getPitch();
            long each = Math.max(0, getConfig().getLong("earn.playing-10-minutes"));
            if (active && plays(p)) {
                t.minutes++;
                t.dirty = true;
                if (t.minutes % 10 == 0 && t.minutes / 10 * each <= getConfig().getLong("earn.playing-daily-limit")) {
                    t.unsaved += each;
                }
            }
            flush(p.getUniqueId());
            if (!t.day.equals(day)) {
                try {
                    Today next = load(p);
                    today.put(p.getUniqueId(), next);
                    long bonus = giveBonus(p, next);
                    if (bonus > 0) {
                        tell(p, "A new day! " + money(bonus) + " for playing today.");
                    }
                } catch (BankException e) {
                    report(e);
                }
            }
        }
    }

    private void flush(UUID u) {
        Today t = today.get(u);
        if (t == null || !t.dirty) {
            return;
        }
        try {
            bank.earned(u, t.day, new Bank.Day(t.minutes, t.kills, t.bonus), t.unsaved);
            t.unsaved = 0;
            t.dirty = false;
        } catch (BankException | Refused e) {
            getLogger().log(Level.SEVERE, "Could not save what a player earned. It is tried again in a minute", e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer == null || !(e.getEntity() instanceof Enemy) || e.getEntityType() == EntityType.ENDERMAN
                || e.getEntity().fromMobSpawner() || !plays(killer)) {
            return;
        }
        Today t = today.get(killer.getUniqueId());
        long each = Math.max(0, getConfig().getLong("earn.hostile-mob"));
        if (t != null && each > 0 && (t.kills + 1) * each <= getConfig().getLong("earn.hostile-mob-daily-limit")) {
            t.kills++;
            t.unsaved += each;
            t.dirty = true;
        }
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        AdvancementDisplay d = e.getAdvancement().getDisplay();
        Today t = today.get(e.getPlayer().getUniqueId());
        // Only the game's own ones: datapacks use hidden advancements that repeat.
        if (d == null || t == null || !e.getAdvancement().getKey().getNamespace().equals("minecraft") || !plays(e.getPlayer())) {
            return;
        }
        long pay = Math.max(0, getConfig().getLong("earn.advancement-" + d.frame().name().toLowerCase(Locale.ROOT)));
        // The id stops a second payment when an advancement is taken away and earned again.
        payout("advancement:" + e.getAdvancement().getKey(), e.getPlayer().getUniqueId(), pay,
                "Advancement " + PaperComponents.plainTextSerializer().serialize(d.title()));
    }

    /** Pays a reward once per id, and tells the player if they are here. */
    boolean payout(String id, UUID player, long amount, String note) {
        if (amount <= 0) {
            return false;
        }
        try {
            if (!bank.payout(id, player, amount, note)) {
                return false;
            }
        } catch (Refused e) {
            getLogger().warning("Reward " + id + " for " + player + " was not paid: " + e.getMessage());
            return false;
        } catch (BankException e) {
            report(e);
            return false;
        }
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            tell(p, signed(amount) + ". " + note + (note.endsWith("!") ? "" : "!"));
        }
        return true;
    }

    // ---- chat ----------------------------------------------------------

    void refreshClan(UUID player) {
        Bank.Clan c = bank.clanOf(player);
        if (c == null) {
            clanNames.remove(player);
        } else {
            clanNames.put(player, c.name());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        String clan = clanNames.get(e.getPlayer().getUniqueId());
        Component title = nobles.chatTitle(e.getPlayer().getUniqueId());
        boolean showClan = clan != null && getConfig().getBoolean("clans.show-in-chat", true);
        if (!showClan && title.equals(Component.empty())) {
            return;
        }
        var before = e.renderer();
        Component tag = !showClan ? title : Component.empty().append(Component.text("[" + clan, NamedTextColor.AQUA))
                .append(nobles.chatStars(e.getPlayer().getUniqueId())).append(Component.text("] ", NamedTextColor.AQUA)).append(title);
        e.renderer((source, name, message, viewer) -> Component.empty().append(tag).append(before.render(source, name, message, viewer)));
    }

    // ---- text ----------------------------------------------------------

    void tell(CommandSender to, String line) {
        to.sendMessage(TAG.append(Component.text(line, NamedTextColor.GRAY)));
    }

    void ding(Player p, String sound, float pitch) {
        p.playSound(Sound.sound(Key.key(sound), Sound.Source.MASTER, 0.6f, pitch), Sound.Emitter.self());
    }

    static String number(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    String manyName() {
        return getConfig().getString("currency.many", "beans");
    }

    String money(long n) {
        return number(n) + " " + (Math.abs(n) == 1 ? getConfig().getString("currency.one", "bean") : manyName());
    }

    String signed(long n) {
        return (n > 0 ? "+" : "") + money(n);
    }

    long balance(Player p) {
        return bank.balance(Bank.account(p.getUniqueId()));
    }

    Material icon() {
        Material m = Material.matchMaterial(getConfig().getString("currency.icon", "COCOA_BEANS"));
        return m == null || !m.isItem() || m.isAir() ? Material.COCOA_BEANS : m;
    }
}
