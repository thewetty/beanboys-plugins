package net.thewetty.communityquests;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

public final class CommunityQuestsPlugin extends JavaPlugin implements Listener {

    /** A finished quest whose reward some players may still have to collect. */
    private static final class Finished {
        String title;
        String goal;
        long until;
        int levels;
        List<ItemStack> items = new ArrayList<>();
        Set<UUID> paid = new HashSet<>();
        /** What did not fit in a player's inventory. */
        Map<UUID, List<ItemStack>> leftover = new HashMap<>();
    }

    private final Map<String, Quest> quests = new LinkedHashMap<>();
    private NamespacedKey quietKey;

    // ---- saved state ---------------------------------------------------
    private String questId = "";
    private long endsAt;
    private int progress;
    private boolean done;
    private final Map<UUID, Integer> helped = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Set<UUID> introduced = new HashSet<>();
    private final List<Finished> finished = new ArrayList<>();
    /** Blocks players placed during this quest, per world, so placing and re-mining them earns nothing. */
    private final Map<UUID, Set<Long>> placed = new HashMap<>();
    private boolean dirty;
    private boolean placedDirty;

    private final Map<UUID, Long> lastBar = new HashMap<>();

    // ---- start and stop ------------------------------------------------

    @Override
    public void onEnable() {
        saveDefaultConfig();
        quietKey = new NamespacedKey(this, "quiet");
        readQuests();
        load();
        rollOver();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new TradeListener(this), this);
        getServer().getScheduler().runTaskTimer(this, this::rollOver, 200L, 200L);
        getServer().getScheduler().runTaskTimer(this, this::save, 1200L, 1200L);
    }

    @Override
    public void onDisable() {
        save();
    }

    private void readQuests() {
        quests.clear();
        ConfigurationSection all = getConfig().getConfigurationSection("quests");
        if (all == null) {
            return;
        }
        for (String id : all.getKeys(false)) {
            ConfigurationSection c = all.getConfigurationSection(id);
            try {
                if (c == null) {
                    throw new IllegalArgumentException("it has no settings");
                }
                quests.put(id, Quest.read(id, c));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Quest \"" + id + "\" in config.yml is skipped: " + e.getMessage());
            }
        }
    }

    // ---- weeks ---------------------------------------------------------

    private ZoneId zone() {
        try {
            return ZoneId.of(getConfig().getString("time-zone", "America/New_York"));
        } catch (DateTimeException e) {
            return ZoneId.of("America/New_York");
        }
    }

    private long nextEnd() {
        DayOfWeek day;
        try {
            day = DayOfWeek.valueOf(getConfig().getString("week-starts", "MONDAY").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            day = DayOfWeek.MONDAY;
        }
        ZonedDateTime now = ZonedDateTime.now(zone());
        LocalDate end = now.toLocalDate().with(TemporalAdjusters.next(day));
        ZonedDateTime at = end.atStartOfDay(zone());
        // A quest that starts mid-week gets at least four days, or it runs through the next week too.
        if (Duration.between(now, at).toDays() < 4) {
            at = end.plusWeeks(1).atStartOfDay(zone());
        }
        return at.toInstant().toEpochMilli();
    }

    private Quest quest() {
        return quests.get(questId);
    }

    private void rollOver() {
        long now = System.currentTimeMillis();
        if (finished.removeIf(f -> f.until < now)) {
            dirty = true;
        }
        if (quests.isEmpty() || (quest() != null && now < endsAt)) {
            return;
        }
        Quest old = quest();
        if (old != null && !done) {
            say(text("Time's up! We got to ", NamedTextColor.GRAY)
                    .append(text(number(progress) + " of " + number(old.amount()), NamedTextColor.YELLOW))
                    .append(text(" on " + old.title() + ". Good try, everyone!", NamedTextColor.GRAY)));
        }
        startNext();
    }

    private void startNext() {
        List<String> order = List.copyOf(quests.keySet());
        // An id that is no longer in the config gives -1, so the list starts from the top.
        questId = order.get((order.indexOf(questId) + 1) % order.size());
        endsAt = nextEnd();
        progress = 0;
        done = false;
        helped.clear();
        introduced.clear();
        placed.clear();
        dirty = true;
        placedDirty = true;
        save();
        Bukkit.getOnlinePlayers().forEach(this::introduce);
    }

    private void introduce(Player p) {
        Quest q = quest();
        if (q == null || done || !introduced.add(p.getUniqueId())) {
            return;
        }
        dirty = true;
        p.showTitle(Title.title(text(q.title(), NamedTextColor.GOLD), text(q.goal() + " together", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1))));
        play(p, "minecraft:block.bell.use", 1f);
        p.sendMessage(tag().append(text("New community quest: ", NamedTextColor.GRAY))
                .append(text(q.goal() + " together", NamedTextColor.YELLOW))
                .append(text(". Type /quest to see how it's going.", NamedTextColor.GRAY)));
    }

    // ---- progress ------------------------------------------------------

    void count(Player p, Quest.Type type, String name, int n) {
        Quest q = quest();
        if (n < 1 || !wants(type) || !q.counts(name)) {
            return;
        }
        add(p, n);
    }

    /** True while the running quest is unfinished and of this type. */
    private boolean wants(Quest.Type type) {
        Quest q = quest();
        return q != null && !done && q.type() == type && System.currentTimeMillis() < endsAt;
    }

    private void add(Player p, int n) {
        Quest q = quest();
        if (p != null) {
            if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
                return;
            }
            helped.merge(p.getUniqueId(), n, Integer::sum);
            names.put(p.getUniqueId(), p.getName());
        }
        int before = progress;
        progress = (int) Math.min(q.amount(), (long) progress + n);
        dirty = true;
        if (progress >= q.amount()) {
            finish(q);
            return;
        }
        for (int percent : new int[] {75, 50, 25}) {
            long mark = (long) q.amount() * percent / 100;
            if (before < mark && progress >= mark) {
                say(text("We're " + percent + "% of the way there! ", NamedTextColor.GREEN)
                        .append(text(q.goal() + " together.", NamedTextColor.GRAY)));
                Bukkit.getOnlinePlayers().forEach(o -> play(o, "minecraft:entity.player.levelup", 1.4f));
                break;
            }
        }
        if (p != null) {
            showBar(p, q);
        }
    }

    /** A short line above the hotbar for whoever is helping. It fades by itself. */
    private void showBar(Player p, Quest q) {
        long now = System.currentTimeMillis();
        if (now - lastBar.getOrDefault(p.getUniqueId(), 0L) < 500
                || p.getPersistentDataContainer().has(quietKey, PersistentDataType.BYTE)) {
            return;
        }
        lastBar.put(p.getUniqueId(), now);
        p.sendActionBar(text(q.title() + "  ", NamedTextColor.GOLD)
                .append(text(number(progress) + " / " + number(q.amount()), NamedTextColor.WHITE)));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        if (wants(Quest.Type.MINE) || wants(Quest.Type.HARVEST)) {
            // Crops that have to grow can't be cheated by placing them.
            if (quest().counts(b.getType().name()) && !(quest().type() == Quest.Type.HARVEST && b.getBlockData() instanceof Ageable)) {
                placed.computeIfAbsent(b.getWorld().getUID(), k -> new HashSet<>()).add(b.getBlockKey());
                placedDirty = true;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Set<Long> here = placed.get(b.getWorld().getUID());
        if (here != null && here.remove(b.getBlockKey())) {
            placedDirty = true;
            return;
        }
        String name = b.getType().name();
        count(e.getPlayer(), Quest.Type.MINE, name, 1);
        if (!(b.getBlockData() instanceof Ageable a) || a.getAge() == a.getMaximumAge()) {
            count(e.getPlayer(), Quest.Type.HARVEST, name, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer == null || !wants(Quest.Type.KILL)) {
            return;
        }
        String name = e.getEntityType().name();
        Quest q = quest();
        boolean monster = e.getEntity() instanceof Enemy && q.targets().contains(Quest.MONSTERS) && !q.exclude().contains(name);
        if (monster || q.counts(name)) {
            add(killer, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH && e.getCaught() instanceof org.bukkit.entity.Item item) {
            count(e.getPlayer(), Quest.Type.FISH, item.getItemStack().getType().name(), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (e.getBreeder() instanceof Player p) {
            count(p, Quest.Type.BREED, e.getEntityType().name(), 1);
        }
    }

    // ---- finish and reward ---------------------------------------------

    private void finish(Quest q) {
        done = true;
        placed.clear();
        placedDirty = true;
        Finished f = new Finished();
        f.title = q.title();
        f.goal = q.goal();
        f.until = Instant.now().plus(Duration.ofDays(Math.max(1, getConfig().getInt("reward-days", 28)))).toEpochMilli();
        f.levels = q.levels();
        q.items().forEach(i -> f.items.add(i.clone()));
        finished.add(f);
        dirty = true;

        celebrate(Bukkit.getOnlinePlayers(), q.goal());
        say(text("We did it! ", NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(text(q.goal() + ": done!", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));
        List<UUID> top = top();
        if (!top.isEmpty()) {
            say(text("Top helpers: ", NamedTextColor.GRAY).append(text(topLine(top), NamedTextColor.WHITE)));
        }
        Bukkit.getOnlinePlayers().forEach(this::pay);
        save();
    }

    /** Gives a player everything they have coming that fits. The rest waits for /quest claim. */
    private void pay(Player p) {
        if (p.isDead()) {
            return; // Anything given now would be gone after respawning. onRespawn pays instead.
        }
        UUID id = p.getUniqueId();
        boolean changed = false;
        boolean waiting = false;
        for (Finished f : finished) {
            List<ItemStack> give;
            if (f.paid.add(id)) {
                give = f.items;
                p.giveExpLevels(f.levels);
                payMoney(p, f);
                p.sendMessage(tag().append(text("Your reward for " + f.title + ": ", NamedTextColor.GRAY))
                        .append(rewardLine(f.levels, f.items)));
                changed = true;
            } else if (f.leftover.containsKey(id)) {
                give = f.leftover.remove(id);
                changed = true;
            } else {
                continue;
            }
            List<ItemStack> rest = new ArrayList<>();
            for (ItemStack item : give) {
                rest.addAll(p.getInventory().addItem(item.clone()).values());
            }
            if (!rest.isEmpty()) {
                f.leftover.put(id, rest);
                waiting = true;
            }
        }
        if (waiting) {
            p.sendMessage(tag().append(text("Your inventory is full. Make room, then type /quest claim for the rest.", NamedTextColor.RED)));
        }
        if (changed) {
            // Write both sides now, so a crash can't pay twice or lose the reward.
            dirty = true;
            save();
            p.saveData();
        }
    }

    /** Asks BeanBank to pay, if it is there. It pays each player once per id, and tells them itself. */
    private void payMoney(Player p, Finished f) {
        long money = getConfig().getLong("reward-money", 500);
        if (money > 0 && getServer().getPluginManager().isPluginEnabled("BeanBank")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "bank payout " + p.getUniqueId() + " " + money
                    + " quest-" + f.until + " Community quest " + f.title);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // Give the game a few seconds to finish loading before anything pops up.
        getServer().getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline() || p.isDead()) {
                return;
            }
            List<Finished> missed = finished.stream().filter(f -> !f.paid.contains(p.getUniqueId())).toList();
            if (missed.isEmpty()) {
                introduce(p);
                return;
            }
            celebrate(List.of(p), missed.getLast().goal);
            pay(p);
            getServer().getScheduler().runTaskLater(this, () -> {
                if (p.isOnline()) {
                    introduce(p);
                }
            }, 160L);
        }, 100L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && finished.stream().anyMatch(f -> !f.paid.contains(p.getUniqueId()))) {
                pay(p);
            }
        }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastBar.remove(e.getPlayer().getUniqueId());
    }

    /** Title, fanfare and fireworks. The fireworks are only particles and sound, so they can't hurt or trigger anything. */
    private void celebrate(Collection<? extends Player> who, String goal) {
        List<Player> players = List.copyOf(who);
        for (Player p : players) {
            p.showTitle(Title.title(text("QUEST COMPLETE!", NamedTextColor.GOLD, TextDecoration.BOLD),
                    text(goal + ": done!", NamedTextColor.YELLOW),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(1))));
            play(p, "minecraft:ui.toast.challenge_complete", 1f);
        }
        new BukkitRunnable() {
            private int left = 12;

            @Override
            public void run() {
                for (Player p : players) {
                    if (p.isOnline()) {
                        firework(p);
                    }
                }
                if (--left <= 0) {
                    cancel();
                }
            }
        }.runTaskTimer(this, 10L, 10L);
    }

    private static final Color[] COLORS = {Color.fromRGB(0xFF5555), Color.fromRGB(0xFFAA00), Color.fromRGB(0xFFFF55),
            Color.fromRGB(0x55FF55), Color.fromRGB(0x55FFFF), Color.fromRGB(0xFF55FF)};

    private void firework(Player p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // Somewhere ahead of where the player is looking, a little above their head.
        Vector ahead = p.getLocation().getDirection().setY(0);
        if (ahead.lengthSquared() < 0.01) {
            ahead = new Vector(1, 0, 0);
        }
        ahead.normalize().rotateAroundY(r.nextDouble(-0.7, 0.7)).multiply(r.nextDouble(7, 11));
        Location at = p.getEyeLocation().add(ahead).add(0, r.nextDouble(2, 5), 0);
        Particle.DustOptions dust = new Particle.DustOptions(COLORS[r.nextInt(COLORS.length)], 1.8f);
        for (int i = 0; i < 70; i++) {
            Vector v = new Vector(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
            if (v.lengthSquared() < 0.001) {
                continue;
            }
            v.normalize().multiply(2.2);
            p.spawnParticle(Particle.DUST, at.clone().add(v), 1, 0, 0, 0, 0, dust);
        }
        p.spawnParticle(Particle.FIREWORK, at, 40, 0.2, 0.2, 0.2, 0.18);
        play(p, r.nextBoolean() ? "minecraft:entity.firework_rocket.large_blast" : "minecraft:entity.firework_rocket.twinkle",
                r.nextFloat(0.9f, 1.2f));
    }

    // ---- text ----------------------------------------------------------

    private static TextComponent text(String s, NamedTextColor color, TextDecoration... style) {
        return Component.text(s, color, style);
    }

    private static Component tag() {
        return text("★ ", NamedTextColor.GOLD);
    }

    private static void say(Component line) {
        Bukkit.broadcast(tag().append(line));
    }

    private void play(Player p, String sound, float pitch) {
        float volume = (float) Math.clamp(getConfig().getDouble("sound-volume", 0.7), 0, 1);
        if (volume > 0) {
            p.playSound(Sound.sound(Key.key(sound), Sound.Source.MASTER, volume, pitch), Sound.Emitter.self());
        }
    }

    private static String number(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static Component rewardLine(int levels, List<ItemStack> items) {
        List<Component> parts = new ArrayList<>();
        for (ItemStack i : items) {
            parts.add(text(i.getAmount() + " ", NamedTextColor.AQUA).append(i.effectiveName().colorIfAbsent(NamedTextColor.AQUA)));
        }
        if (levels > 0) {
            parts.add(text(levels + " levels", NamedTextColor.AQUA));
        }
        return Component.join(net.kyori.adventure.text.JoinConfiguration.separator(text(", ", NamedTextColor.GRAY)), parts);
    }

    private List<UUID> top() {
        return helped.entrySet().stream()
                .sorted(Map.Entry.<UUID, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(5).map(Map.Entry::getKey).toList();
    }

    private String topLine(List<UUID> top) {
        return String.join(", ", top.stream()
                .map(u -> names.getOrDefault(u, "someone") + " " + number(helped.get(u))).toList());
    }

    private String timeLeft() {
        Duration d = Duration.ofMillis(Math.max(0, endsAt - System.currentTimeMillis()));
        String day = Instant.ofEpochMilli(endsAt).atZone(zone()).getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.US);
        if (d.toDays() >= 1) {
            return d.toDays() + (d.toDays() == 1 ? " day" : " days") + " left, until " + day;
        }
        return d.toHours() >= 1 ? d.toHours() + (d.toHours() == 1 ? " hour left" : " hours left") : "less than an hour left";
    }

    private void showStatus(CommandSender to) {
        Quest q = quest();
        if (q == null) {
            to.sendMessage(tag().append(text("There is no community quest right now.", NamedTextColor.GRAY)));
            return;
        }
        to.sendMessage(tag().append(text(q.title(), NamedTextColor.GOLD, TextDecoration.BOLD)));
        to.sendMessage(text(q.goal() + " together", NamedTextColor.YELLOW));
        int filled = (int) (20L * progress / q.amount());
        // Rounded down, so it never says 100% early.
        to.sendMessage(text("■".repeat(filled), NamedTextColor.GREEN).append(text("■".repeat(20 - filled), NamedTextColor.DARK_GRAY))
                .append(text("  " + number(progress) + " / " + number(q.amount()) + " (" + 100L * progress / q.amount() + "%)", NamedTextColor.WHITE)));
        to.sendMessage(text(done ? "Finished! The next quest starts in: " + timeLeft().replaceFirst(" left.*", "") + "."
                : timeLeft().substring(0, 1).toUpperCase(Locale.US) + timeLeft().substring(1) + ".", NamedTextColor.GRAY));
        to.sendMessage(text("Everyone gets: ", NamedTextColor.GRAY).append(rewardLine(q.levels(), q.items())));
        List<UUID> top = top();
        if (!top.isEmpty()) {
            to.sendMessage(text("Top helpers: ", NamedTextColor.GRAY).append(text(topLine(top), NamedTextColor.WHITE)));
        }
        if (to instanceof Player p && !top.contains(p.getUniqueId())) {
            to.sendMessage(text("You: " + number(helped.getOrDefault(p.getUniqueId(), 0)), NamedTextColor.GRAY));
        }
    }

    // ---- command -------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (List.of("add", "skip", "reload", "test").contains(sub) && !sender.hasPermission("communityquests.admin")) {
            sub = "help";
        }
        switch (sub) {
            case "" -> showStatus(sender);
            case "claim" -> {
                if (sender instanceof Player p) {
                    boolean any = finished.stream().anyMatch(f -> !f.paid.contains(p.getUniqueId()) || f.leftover.containsKey(p.getUniqueId()));
                    if (any) {
                        pay(p);
                    } else {
                        p.sendMessage(tag().append(text("You have no rewards waiting.", NamedTextColor.GRAY)));
                    }
                } else {
                    sender.sendMessage("Only players can claim rewards.");
                }
            }
            case "quiet" -> {
                if (sender instanceof Player p) {
                    var data = p.getPersistentDataContainer();
                    boolean quiet = !data.has(quietKey, PersistentDataType.BYTE);
                    if (quiet) {
                        data.set(quietKey, PersistentDataType.BYTE, (byte) 1);
                    } else {
                        data.remove(quietKey);
                    }
                    p.sendMessage(tag().append(text(quiet ? "The quest counter above your hotbar is off. Type /quest quiet to bring it back."
                            : "The quest counter above your hotbar is on.", NamedTextColor.GRAY)));
                } else {
                    sender.sendMessage("Only players have a counter.");
                }
            }
            case "add" -> {
                int n;
                try {
                    n = Integer.parseInt(args.length > 1 ? args[1] : "");
                } catch (NumberFormatException e) {
                    n = 0;
                }
                if (n < 1 || quest() == null || done) {
                    sender.sendMessage(n < 1 ? "Use: quest add <number>" : "No quest is running.");
                } else {
                    add(null, n);
                    sender.sendMessage("Added. The quest is at " + number(progress) + " of " + number(quest().amount()) + ".");
                }
            }
            case "skip" -> {
                if (quests.isEmpty()) {
                    sender.sendMessage("config.yml has no working quests.");
                } else {
                    startNext();
                    sender.sendMessage("Now running: " + quest().title() + ".");
                }
            }
            case "reload" -> {
                reloadConfig();
                readQuests();
                rollOver();
                // A smaller goal may already be reached.
                if (quest() != null && !done && progress >= quest().amount()) {
                    finish(quest());
                }
                sender.sendMessage("CommunityQuests reloaded, " + quests.size() + " quests. Now running: "
                        + (quest() == null ? "none" : quest().title()) + ".");
            }
            case "test" -> {
                celebrate(Bukkit.getOnlinePlayers(), quest() == null ? "Test the celebration" : quest().goal());
                sender.sendMessage("Playing the celebration. Nothing is counted or given.");
            }
            default -> sender.sendMessage(tag().append(text("Use /quest to see the goal, /quest claim for waiting rewards, "
                    + "or /quest quiet to hide the counter.", NamedTextColor.GRAY)));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> all = new ArrayList<>(List.of("claim", "quiet"));
        if (sender.hasPermission("communityquests.admin")) {
            all.addAll(List.of("add", "skip", "reload", "test"));
        }
        return all.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }

    // ---- files ---------------------------------------------------------

    private Path file(String name) {
        return new File(getDataFolder(), name).toPath();
    }

    private void write(String name, String content) throws IOException {
        Path tmp = file(name + ".tmp");
        Files.writeString(tmp, content);
        Files.move(tmp, file(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private void save() {
        try {
            if (dirty) {
                YamlConfiguration y = new YamlConfiguration();
                y.set("quest", questId);
                y.set("ends-at", endsAt);
                y.set("progress", progress);
                y.set("done", done);
                helped.forEach((u, n) -> {
                    y.set("helped." + u + ".count", n);
                    y.set("helped." + u + ".name", names.get(u));
                });
                y.set("introduced", introduced.stream().map(UUID::toString).toList());
                for (int i = 0; i < finished.size(); i++) {
                    Finished f = finished.get(i);
                    String at = "finished." + i + ".";
                    y.set(at + "title", f.title);
                    y.set(at + "goal", f.goal);
                    y.set(at + "until", f.until);
                    y.set(at + "levels", f.levels);
                    y.set(at + "items", f.items);
                    y.set(at + "paid", f.paid.stream().map(UUID::toString).toList());
                    f.leftover.forEach((u, items) -> y.set(at + "leftover." + u, items));
                }
                write("data.yml", y.saveToString());
                dirty = false;
            }
            if (placedDirty) {
                StringBuilder out = new StringBuilder();
                placed.forEach((world, keys) -> keys.forEach(k -> out.append(world).append(' ').append(k).append('\n')));
                write("placed.txt", out.toString());
                placedDirty = false;
            }
        } catch (IOException e) {
            getLogger().severe("Could not save quest progress: " + e);
        }
    }

    private void load() {
        if (Files.exists(file("data.yml"))) {
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.load(file("data.yml").toFile());
                readState(y);
            } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
                getLogger().severe("data.yml can't be read, so it is kept as data.yml.broken and quests start over: " + e.getMessage());
                try {
                    Files.move(file("data.yml"), file("data.yml.broken"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e2) {
                    getLogger().severe("Could not set data.yml aside: " + e2);
                }
                questId = "";
                finished.clear();
                helped.clear();
                introduced.clear();
            }
        }
        if (Files.exists(file("placed.txt"))) {
            try {
                for (String line : Files.readAllLines(file("placed.txt"))) {
                    String[] p = line.split(" ");
                    placed.computeIfAbsent(UUID.fromString(p[0]), k -> new HashSet<>()).add(Long.parseLong(p[1]));
                }
            } catch (IOException | RuntimeException e) {
                getLogger().warning("placed.txt can't be read completely: " + e);
            }
        }
    }

    private void readState(YamlConfiguration y) {
        questId = y.getString("quest", "");
        endsAt = y.getLong("ends-at");
        progress = y.getInt("progress");
        done = y.getBoolean("done");
        ConfigurationSection h = y.getConfigurationSection("helped");
        if (h != null) {
            for (String u : h.getKeys(false)) {
                helped.put(UUID.fromString(u), h.getInt(u + ".count"));
                names.put(UUID.fromString(u), h.getString(u + ".name", "someone"));
            }
        }
        y.getStringList("introduced").forEach(u -> introduced.add(UUID.fromString(u)));
        ConfigurationSection all = y.getConfigurationSection("finished");
        if (all == null) {
            return;
        }
        for (String i : all.getKeys(false)) {
            ConfigurationSection c = all.getConfigurationSection(i);
            Finished f = new Finished();
            f.title = c.getString("title", "");
            f.goal = c.getString("goal", "");
            f.until = c.getLong("until");
            f.levels = c.getInt("levels");
            f.items = items(c.getList("items"));
            c.getStringList("paid").forEach(u -> f.paid.add(UUID.fromString(u)));
            ConfigurationSection l = c.getConfigurationSection("leftover");
            if (l != null) {
                l.getKeys(false).forEach(u -> f.leftover.put(UUID.fromString(u), items(l.getList(u))));
            }
            finished.add(f);
        }
    }

    private static List<ItemStack> items(List<?> raw) {
        List<ItemStack> out = new ArrayList<>();
        if (raw != null) {
            for (Object o : raw) {
                if (o instanceof ItemStack i) {
                    out.add(i);
                }
            }
        }
        return out;
    }
}
