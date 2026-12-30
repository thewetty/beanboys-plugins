package net.thewetty.beanbrew;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class BeanBrewPlugin extends JavaPlugin implements Listener {

    private static final List<String> ADMIN = List.of("status", "block", "unblock", "name", "give", "sober", "reload");

    private BlockList blocked;
    private ZoneId zone;
    private Drinks drinks;
    private Buzz buzz;
    private Cooler cooler;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        readSettings();
        drinks = new Drinks(this);
        buzz = new Buzz(this);
        cooler = new Cooler(this);
        for (Listener l : List.of(this, buzz, cooler)) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        // Looking again and again catches every way an item can reach somebody, also ones no event tells about.
        getServer().getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers().forEach(this::swap), 5, 5);
        Bukkit.getOnlinePlayers().forEach(buzz::load);
        getLogger().info(status());
    }

    @Override
    public void onDisable() {
        if (cooler != null) {
            cooler.closeAll();
            Bukkit.getOnlinePlayers().forEach(buzz::save);
        }
    }

    private void readSettings() {
        reloadConfig();
        blocked = new BlockList(new File(getDataFolder(), "blocked.yml"));
        try {
            zone = ZoneId.of(getConfig().getString("time-zone", "America/New_York"));
        } catch (DateTimeException e) {
            zone = ZoneId.of("America/New_York");
            getLogger().warning("time-zone is not a known time zone, so New York time is used.");
        }
    }

    // ---- who gets what -------------------------------------------------

    /** Closed until somebody has filled in who must be kept out. */
    boolean isOpen() {
        return blocked.problem().isEmpty();
    }

    Drinks.Kind kindFor(Player p) {
        return !isOpen() || blocked.blocks(p.getUniqueId(), p.getName(), zone) != null ? Drinks.Kind.JUICE : Drinks.Kind.BEER;
    }

    /** Every can a blocked player has becomes a juice, in the same place and as many. */
    private void swap(Player p) {
        if (!isOpen() || kindFor(p) != Drinks.Kind.JUICE) {
            return;
        }
        int swapped = 0;
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (Drinks.kind(item) == Drinks.Kind.BEER) {
                p.getInventory().setItem(i, drinks.make(Drinks.Kind.JUICE, item.getAmount()));
                swapped += item.getAmount();
            }
        }
        ItemStack held = p.getItemOnCursor();
        if (Drinks.kind(held) == Drinks.Kind.BEER) {
            p.setItemOnCursor(drinks.make(Drinks.Kind.JUICE, held.getAmount()));
            swapped += held.getAmount();
        }
        if (swapped > 0) {
            tell(p, "Poof! " + (swapped == 1 ? "It turned" : "They turned") + " into " + name(Drinks.Kind.JUICE) + ".");
            sound(p, "minecraft:entity.illusioner.mirror_move", 1.6f);
        }
    }

    // ---- drinking ------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrink(PlayerItemConsumeEvent e) {
        Player p = e.getPlayer();
        if (e.getItem().getType() == Material.MILK_BUCKET) {
            buzz.clear(p);
            return;
        }
        Drinks.Kind kind = Drinks.kind(e.getItem());
        if (kind == null) {
            return;
        }
        if (kind == Drinks.Kind.BEER) {
            if (!isOpen()) {
                e.setCancelled(true);
                tell(p, "The cooler is closed right now.");
                return;
            }
            // What somebody drinks is decided by who they are, not by what is in their hand.
            kind = kindFor(p);
        }
        if (kind == Drinks.Kind.BEER && buzz.isCutOff(p)) {
            e.setCancelled(true);
            tell(p, line("cut-off-lines", kind, 0));
            return;
        }
        int n = total(p, kind) + 1;
        p.getPersistentDataContainer().set(kind.total, PersistentDataType.INTEGER, n);
        buzz.drink(p, kind);
        boolean over = kind == Drinks.Kind.BEER && buzz.level(p) >= buzz.tooMany();
        tell(p, line(over ? "too-many-lines" : kind == Drinks.Kind.BEER ? "lines" : "juice-lines", kind, n));
        if (kind == Drinks.Kind.BEER) {
            getServer().getScheduler().runTaskLater(this, () -> {
                if (p.isOnline() && !p.isDead()) {
                    soundAt(p, "minecraft:entity.player.burp", 0.8f + ThreadLocalRandom.current().nextFloat() * 0.4f);
                }
            }, 15);
        }
        String milestone = getConfig().getString((kind == Drinks.Kind.BEER ? "milestones." : "juice-milestones.") + n);
        if (milestone != null && !milestone.isBlank()) {
            Bukkit.broadcast(Component.text(fill(milestone, kind, n).replace("{player}", p.getName()), NamedTextColor.GOLD));
        }
    }

    /** A brewing stand would turn the drink into something else. */
    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        for (ItemStack item : e.getContents().getContents()) {
            if (Drinks.kind(item) != null) {
                e.setCancelled(true);
                return;
            }
        }
    }

    int total(Player p, Drinks.Kind kind) {
        return p.getPersistentDataContainer().getOrDefault(kind.total, PersistentDataType.INTEGER, 0);
    }

    private String line(String list, Drinks.Kind kind, int n) {
        List<String> lines = getConfig().getStringList(list);
        return lines.isEmpty() ? "Ahhh." : fill(lines.get(ThreadLocalRandom.current().nextInt(lines.size())), kind, n);
    }

    private String fill(String line, Drinks.Kind kind, int n) {
        return line.replace("{drink}", name(kind)).replace("{n}", String.valueOf(n));
    }

    // ---- joining -------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        BlockList.Entry entry = isOpen() ? blocked.blocks(p.getUniqueId(), p.getName(), zone) : null;
        if (entry != null && entry.id() == null) {
            // Blocked by name only so far. With the id, a new name changes nothing.
            try {
                blocked.put(new BlockList.Entry(entry.name(), p.getUniqueId(), entry.until()));
            } catch (IOException ex) {
                getLogger().warning("Could not save blocked.yml: " + ex.getMessage());
            }
        }
        sendPack(p);
    }

    private void sendPack(Player p) {
        String url = getConfig().getString("resource-pack.url", "");
        String sha1 = getConfig().getString("resource-pack.sha1", "").toLowerCase(Locale.ROOT);
        if (url.isBlank() || sha1.isBlank()) {
            return;
        }
        p.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(UUID.nameUUIDFromBytes(("beanbrew:" + sha1).getBytes()), URI.create(url), sha1))
                .prompt(Component.text(getConfig().getString("resource-pack.prompt", ""))).required(false).replace(false).build());
    }

    // ---- commands ------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender to, Command command, String label, String[] args) {
        if (command.getName().equals("cooler")) {
            if (to instanceof Player p) {
                cooler.open(p);
            } else {
                tell(to, "The cooler opens in the game. Settings: brew " + String.join("|", ADMIN));
            }
            return true;
        }
        try {
            admin(to, args);
        } catch (IOException e) {
            tell(to, "Not saved: " + e.getMessage());
        }
        return true;
    }

    private void admin(CommandSender to, String[] args) throws IOException {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        if (List.of("block", "unblock", "name", "give", "sober").contains(sub) && args.length < 2) {
            tell(to, "Use: brew block <player> [first day they may, like 2032-01-01], brew unblock <player>, brew name <what the drink is called>, "
                    + "brew give <player> [how many], brew sober <player>");
            return;
        }
        switch (sub) {
            case "block" -> {
                LocalDate until = null;
                if (args.length > 2 && !args[2].equalsIgnoreCase("never")) {
                    try {
                        until = LocalDate.parse(args[2]);
                    } catch (DateTimeException e) {
                        tell(to, "Write the day like 2032-01-01, or never. Nothing was changed.");
                        return;
                    }
                }
                UUID id = known(args[1]);
                blocked.put(new BlockList.Entry(args[1], id, until));
                tell(to, args[1] + " gets " + name(Drinks.Kind.JUICE) + (until == null ? " from now on." : " until " + until + ".")
                        + (id == null ? " This server doesn't know that account yet, so the name is blocked: check the spelling." : ""));
            }
            case "unblock" -> {
                boolean was = blocked.remove(args[1], known(args[1]));
                tell(to, was ? args[1] + " is off the block list." + (isOpen() ? "" : " The list is empty now, so the cooler is closed for everyone.")
                        : args[1] + " was not on the block list.");
            }
            case "name" -> {
                String name = String.join(" ", List.of(args).subList(1, args.length)).strip();
                getConfig().set("drink-name", name);
                saveConfig();
                tell(to, "The drink is called " + name + " now. Cans people already have keep their old name.");
            }
            case "give" -> {
                Player p = Bukkit.getPlayerExact(args[1]);
                int n = 1;
                try {
                    n = args.length > 2 ? Math.clamp(Integer.parseInt(args[2]), 1, Drinks.STACK) : 1;
                } catch (NumberFormatException e) {
                    p = null;
                }
                if (p == null) {
                    tell(to, "Use: brew give <player who is online> [how many, up to " + Drinks.STACK + "]");
                    return;
                }
                Player who = p;
                who.getInventory().addItem(drinks.make(kindFor(who), n)).values().forEach(rest -> who.getWorld().dropItem(who.getLocation(), rest));
                tell(to, who.getName() + " got " + n + " " + name(kindFor(who)) + ".");
            }
            case "sober" -> {
                Player p = Bukkit.getPlayerExact(args[1]);
                if (p == null) {
                    tell(to, args[1] + " is not online.");
                    return;
                }
                buzz.sober(p);
                tell(to, p.getName() + " is sober.");
            }
            case "reload" -> {
                cooler.closeAll();
                readSettings();
                tell(to, status());
            }
            default -> {
                tell(to, status());
                for (BlockList.Entry e : blocked.entries()) {
                    boolean over = e.until() != null && !LocalDate.now(zone).isBefore(e.until());
                    tell(to, "- " + e.name() + (over ? ": allowed since " : ": " + name(Drinks.Kind.JUICE) + " until ") + (e.until() == null ? "further notice" : e.until())
                            + (e.id() == null ? " (by name only)" : ""));
                }
            }
        }
    }

    private String status() {
        return isOpen() ? "The cooler is open. " + blocked.entries().size() + " on the block list."
                : "The cooler is CLOSED for everyone: " + blocked.problem() + ". Use: brew block <player> <day>";
    }

    /** The account behind a name, from what this server already knows. */
    @SuppressWarnings("deprecation")
    private static UUID known(String name) {
        Player here = Bukkit.getPlayerExact(name);
        if (here != null) {
            return here.getUniqueId();
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return Stream.concat(Bukkit.getWhitelistedPlayers().stream(), Stream.ofNullable(cached))
                .filter(o -> name.equalsIgnoreCase(o.getName())).map(OfflinePlayer::getUniqueId).findFirst().orElse(null);
    }

    @Override
    public List<String> onTabComplete(CommandSender to, Command command, String label, String[] args) {
        if (command.getName().equals("cooler")) {
            return List.of();
        }
        Stream<String> words = switch (args.length) {
            case 1 -> ADMIN.stream();
            case 2 -> switch (args[0].toLowerCase(Locale.ROOT)) {
                case "unblock" -> blocked.entries().stream().map(BlockList.Entry::name);
                case "block", "give", "sober" -> Bukkit.getOnlinePlayers().stream().map(Player::getName);
                default -> Stream.empty();
            };
            default -> Stream.empty();
        };
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return words.filter(w -> w.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    // ---- small things --------------------------------------------------

    Drinks drinks() {
        return drinks;
    }

    Buzz buzz() {
        return buzz;
    }

    String name(Drinks.Kind kind) {
        return kind == Drinks.Kind.BEER ? getConfig().getString("drink-name", "Cold One") : getConfig().getString("juice-name", "Apple Juice");
    }

    /** What BeanBank calls its money. */
    String money() {
        var bank = Bukkit.getPluginManager().getPlugin("BeanBank");
        return bank == null ? "beans" : bank.getConfig().getString("currency.many", "beans");
    }

    static String time(int seconds) {
        return seconds < 120 ? seconds + " seconds" : seconds % 60 == 0 ? seconds / 60 + " minutes" : seconds % 60 == 30 ? seconds / 60 + " and a half minutes"
                : seconds / 60 + " minutes " + seconds % 60 + " seconds";
    }

    void tell(CommandSender to, String text) {
        to.sendMessage(Component.text("[Cooler] ", NamedTextColor.AQUA).append(Component.text(text, NamedTextColor.GRAY)));
    }

    void sound(Player p, String sound, float pitch) {
        p.playSound(p.getLocation(), sound, SoundCategory.PLAYERS, 0.7f, pitch);
    }

    void soundAt(Player p, String sound, float pitch) {
        p.getWorld().playSound(p.getLocation(), sound, SoundCategory.PLAYERS, 0.7f, pitch);
    }
}
