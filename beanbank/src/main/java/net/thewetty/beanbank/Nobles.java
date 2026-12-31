package net.thewetty.beanbank;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * The pot. Beans given to it are gone for good. What a player gave decides their noble rank, and what was given by
 * members of a clan decides its power. Every donation is a line in the bank file, and the totals are kept in memory.
 */
final class Nobles implements Listener {

    enum Rank {
        COMMONER("Commoner", "Commoner", NamedTextColor.GRAY),
        KNIGHT("Knight", "Lady", NamedTextColor.WHITE),
        BARON("Baron", "Baroness", NamedTextColor.GREEN),
        EARL("Earl", "Countess", NamedTextColor.BLUE),
        DUKE("Duke", "Duchess", NamedTextColor.DARK_AQUA),
        PRINCE("Prince", "Princess", NamedTextColor.LIGHT_PURPLE),
        KING("King", "Queen", NamedTextColor.GOLD);

        private final String first;
        private final String second;
        private final NamedTextColor color;

        Rank(String first, String second, NamedTextColor color) {
            this.first = first;
            this.second = second;
            this.color = color;
        }

        String both() {
            return first + " or " + second;
        }
    }

    /** One player's place in the list. told is the rank they last heard about. */
    private record Donor(UUID id, String name, long total, int place, Rank rank) {}

    private record Choice(boolean second, boolean sparkle, int told) {}

    private static final Choice NONE = new Choice(false, true, 0);

    private final BeanBankPlugin plugin;
    private final NamespacedKey key;
    private Map<UUID, Donor> donors = new HashMap<>();
    /** The same people, the biggest donor first. */
    private List<Donor> order = List.of();
    private Map<Long, Long> pots = new HashMap<>();
    private final Map<UUID, Choice> choices = new HashMap<>();
    /** Power of the clan of everyone online, for the many hits in a fight. Renewed every second. */
    private final Map<UUID, Integer> power = new HashMap<>();
    /** Titles for the chat, which runs on another thread. */
    private final Map<UUID, Component> titles = new ConcurrentHashMap<>();
    private final Map<UUID, Component> stars = new ConcurrentHashMap<>();

    Nobles(BeanBankPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "noble");
        bank().run("CREATE TABLE IF NOT EXISTS donations(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, player TEXT NOT NULL,"
                + " clan INTEGER, amount INTEGER NOT NULL CHECK(amount>0))");
        bank().run("CREATE TABLE IF NOT EXISTS nobles(player TEXT PRIMARY KEY, second INTEGER NOT NULL, sparkle INTEGER NOT NULL, told INTEGER NOT NULL)");
        bank().all(r -> choices.put(UUID.fromString(r.getString(1)), new Choice(r.getInt(2) != 0, r.getInt(3) != 0, r.getInt(4))),
                "SELECT player, second, sparkle, told FROM nobles");
        load();
    }

    private Bank bank() {
        return plugin.bank();
    }

    private boolean on() {
        return plugin.noble().getBoolean("enabled");
    }

    private int setting(String name) {
        return Math.max(0, plugin.noble().getInt(name));
    }

    private int setting(Rank r, String name) {
        return r == Rank.COMMONER ? 0 : setting("ranks." + r.name().toLowerCase(Locale.ROOT) + "." + name);
    }

    // ---- who has which rank --------------------------------------------

    /** Reads the totals and gives out the ranks. Also after a change of the settings. */
    void load() {
        record Sum(UUID id, String name, long total) {}
        // Whoever reached the same total first stays ahead.
        List<Sum> sums = bank().all(r -> new Sum(UUID.fromString(r.getString(1)), r.getString(2), r.getLong(3)),
                "SELECT d.player, a.name, SUM(d.amount) AS total FROM donations d JOIN accounts a ON a.id='player:'||d.player"
                        + " GROUP BY d.player ORDER BY total DESC, MAX(d.id)");
        List<Donor> list = new ArrayList<>();
        Map<UUID, Donor> map = new HashMap<>();
        for (Sum s : sums) {
            Donor d = new Donor(s.id(), s.name(), s.total(), list.size() + 1, rank(s.total(), list.size() + 1));
            list.add(d);
            map.put(s.id(), d);
        }
        order = list;
        donors = map;
        Map<Long, Long> clans = new HashMap<>();
        bank().all(r -> clans.put(r.getLong(1), r.getLong(2)), "SELECT clan, SUM(amount) FROM donations WHERE clan IS NOT NULL GROUP BY clan");
        pots = clans;
    }

    /** The highest rank with enough beans and a free place, for the donor at this place in the list. */
    private Rank rank(long total, int place) {
        for (int i = Rank.values().length - 1; i > 0; i--) {
            Rank r = Rank.values()[i];
            if (total >= Math.max(1, setting(r, "beans")) && place <= lastPlace(r)) {
                return r;
            }
        }
        return Rank.COMMONER;
    }

    /** Places are counted together with those of the ranks above. */
    private int lastPlace(Rank rank) {
        if (setting(rank, "places") == 0) {
            return Integer.MAX_VALUE;
        }
        int n = 0;
        for (Rank r : Rank.values()) {
            n += r.compareTo(rank) >= 0 ? setting(r, "places") : 0;
        }
        return n;
    }

    /** What this player must have given in total to get the rank today. */
    private long needed(Rank r, UUID player) {
        int last = lastPlace(r);
        List<Donor> others = order.stream().filter(d -> !d.id().equals(player)).toList();
        long beat = last <= others.size() ? others.get(last - 1).total() + 1 : 0;
        return Math.max(Math.max(1, setting(r, "beans")), beat);
    }

    private long total(UUID u) {
        return donors.containsKey(u) ? donors.get(u).total() : 0;
    }

    private Rank rank(UUID u) {
        return donors.containsKey(u) ? donors.get(u).rank() : Rank.COMMONER;
    }

    private String title(UUID u, Rank r) {
        return choices.getOrDefault(u, NONE).second() ? r.second : r.first;
    }

    /** "the King", "an Earl", "a Baron". */
    private String aTitle(UUID u, Rank r) {
        String t = title(u, r);
        return (r == Rank.KING ? "the " : r == Rank.EARL && t.startsWith("E") ? "an " : "a ") + t;
    }

    private void choose(UUID u, Choice c) {
        bank().run("INSERT OR REPLACE INTO nobles(player, second, sparkle, told) VALUES(?, ?, ?, ?)", u, c.second() ? 1 : 0, c.sparkle() ? 1 : 0, c.told());
        choices.put(u, c);
    }

    // ---- clans ---------------------------------------------------------

    private List<Long> levels() {
        return plugin.noble().getLongList("clan.levels");
    }

    private int powerOf(long pot) {
        return (int) levels().stream().filter(l -> pot >= l).count();
    }

    private String clanBonus(int power) {
        return power == 0 ? "no bonus yet" : "+" + power * setting("clan.damage-percent") + "% damage to monsters, and each member may own "
                + BeanBankPlugin.number((long) power * setting("clan.more-land")) + " more blocks of land";
    }

    /** One line about a clan's pot. */
    String clanLine(Bank.Clan c) {
        long pot = pots.getOrDefault(c.id(), 0L);
        int now = powerOf(pot);
        return "Clan power: " + now + " of " + levels().size() + ", " + clanBonus(now) + ". "
                + (now < levels().size() ? plugin.money(levels().get(now) - pot) + " more in the pot for the next one." : "That is the highest.");
    }

    /** How many blocks of land this player may own on top of what everyone may. */
    long moreLand(UUID u) {
        Bank.Clan c = on() ? bank().clanOf(u) : null;
        return c == null ? 0 : (long) powerOf(pots.getOrDefault(c.id(), 0L)) * setting("clan.more-land");
    }

    boolean isOn() {
        return on();
    }

    // ---- /donate -------------------------------------------------------

    void donate(Player p, String[] args) {
        if (!on()) {
            throw new Refused("The pot is closed right now.");
        }
        if (args.length == 0 || args.length > 2 || args.length == 2 && !args[1].equalsIgnoreCase("confirm")) {
            throw new Refused("Use: /donate <amount>. What you give is gone for good. It raises your noble rank, and your clan's power. /noble shows both.");
        }
        UUID u = p.getUniqueId();
        long have = plugin.balance(p);
        long n = args[0].equalsIgnoreCase("all") ? have : Commands.amount(args[0]);
        long least = Math.max(1, setting("minimum"));
        if (n < least) {
            throw new Refused("The smallest donation is " + plugin.money(least) + ".");
        }
        if (n > have) {
            throw new Refused("You only have " + plugin.money(have) + ".");
        }
        Bank.Clan c = bank().clanOf(u);
        if (args.length == 1) {
            plugin.tell(p, "You would give " + plugin.money(n) + " for good, " + plugin.money(total(u) + n) + " in total." + (c == null ? "" : " It also counts for " + c.name() + "."));
            Rank then = after(u, n);
            plugin.tell(p, then != rank(u) ? "That makes you " + aTitle(u, then) + "!" : then == Rank.KING ? "You stay " + aTitle(u, then) + "." : next(u, total(u) + n, then));
            plugin.tell(p, "To do it, type /donate " + n + " confirm.");
            return;
        }
        Rank before = rank(u);
        int powerBefore = c == null ? 0 : powerOf(pots.getOrDefault(c.id(), 0L));
        bank().change(() -> {
            bank().adjust(Bank.account(u), -n, "DONATE", "Into the pot" + (c == null ? "" : ", also for " + c.name()));
            bank().run("INSERT INTO donations(at, player, clan, amount) VALUES(?, ?, ?, ?)", System.currentTimeMillis(), u, c == null ? null : c.id(), n);
        });
        load();
        Rank now = rank(u);
        plugin.tell(p, "You gave " + plugin.money(n) + " to the pot. You have " + plugin.money(plugin.balance(p)) + " left.");
        plugin.ding(p, "minecraft:entity.experience_orb.pickup", 0.8f);
        if (now.compareTo(before) > 0) {
            all(p.getName() + " is now " + aTitle(u, now) + "!", now.color);
            plugin.tell(p, "You get " + bonus(now) + ".");
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o == p || now.compareTo(Rank.DUKE) >= 0) {
                    plugin.ding(o, "minecraft:ui.toast.challenge_complete", 1f);
                }
            }
            choose(u, new Choice(choices.getOrDefault(u, NONE).second(), choices.getOrDefault(u, NONE).sparkle(), now.ordinal()));
        } else if (now != Rank.KING) {
            plugin.tell(p, next(u, total(u), now));
        }
        if (c != null) {
            int powerNow = powerOf(pots.getOrDefault(c.id(), 0L));
            if (powerNow > powerBefore) {
                all("The clan " + c.name() + " has power " + powerNow + " now!", NamedTextColor.AQUA);
            }
            plugin.tell(p, clanLine(c));
        }
        refresh();
    }

    /** The rank a player would have after giving this much more. */
    private Rank after(UUID u, long more) {
        long total = total(u) + more;
        int place = 1 + (int) order.stream().filter(d -> !d.id().equals(u) && d.total() >= total).count();
        return rank(total, place);
    }

    private String next(UUID u, long total, Rank now) {
        Rank up = Rank.values()[now.ordinal() + 1];
        return "Next is " + title(u, up) + ", with " + plugin.money(Math.max(1, needed(up, u) - total)) + " more.";
    }

    private void all(String line, NamedTextColor color) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.sendMessage(BeanBankPlugin.TAG.append(Component.text(line, color)));
        }
        plugin.getLogger().info(line);
    }

    private String bonus(Rank r) {
        List<String> out = new ArrayList<>();
        if (setting(r, "xp-percent") > 0) {
            out.add("+" + setting(r, "xp-percent") + "% experience");
        }
        if (setting(r, "hearts") > 0) {
            out.add("+" + setting(r, "hearts") + (setting(r, "hearts") == 1 ? " heart" : " hearts"));
        }
        if (setting(r, "fall-blocks") > 0) {
            out.add("safe falls " + setting(r, "fall-blocks") + " blocks deeper");
        }
        if (setting(r, "speed-percent") > 0) {
            out.add("+" + setting(r, "speed-percent") + "% speed");
        }
        if (setting(r, "luck") > 0) {
            out.add("more luck when fishing");
        }
        return out.isEmpty() ? "a title" : String.join(", ", out);
    }

    // ---- /noble --------------------------------------------------------

    void noble(CommandSender to, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "ranks" -> {
                for (int i = Rank.values().length - 1; i > 0; i--) {
                    Rank r = Rank.values()[i];
                    int places = setting(r, "places");
                    to.sendMessage(Component.text(r.both(), r.color).append(Component.text(", from " + plugin.money(setting(r, "beans"))
                            + (places == 0 ? "" : places == 1 ? ", only the biggest donor" : ", only " + places + " players") + ": " + bonus(r) + ".", NamedTextColor.GRAY)));
                }
            }
            case "top" -> {
                plugin.tell(to, order.isEmpty() ? "Nobody has given anything yet." : "The biggest donors:");
                for (Donor d : order.subList(0, Math.min(10, order.size()))) {
                    to.sendMessage(Component.text("  " + d.place() + ". ", NamedTextColor.GRAY)
                            .append(Component.text((d.rank() == Rank.COMMONER ? "" : title(d.id(), d.rank()) + " ") + d.name(), d.rank().color))
                            .append(Component.text("  " + plugin.money(d.total()), NamedTextColor.GOLD)));
                }
            }
            case "clans" -> {
                List<Bank.Clan> list = bank().clans().stream()
                        .sorted((a, b) -> Long.compare(pots.getOrDefault(b.id(), 0L), pots.getOrDefault(a.id(), 0L))).limit(10).toList();
                plugin.tell(to, list.isEmpty() ? "There are no clans yet." : "The strongest clans:");
                for (Bank.Clan c : list) {
                    long pot = pots.getOrDefault(c.id(), 0L);
                    plugin.tell(to, c.name() + ": power " + powerOf(pot) + ", " + plugin.money(pot) + " in the pot.");
                }
            }
            case "undo" -> undo(to, args);
            case "", "title", "sparkle" -> {
                if (!(to instanceof Player p)) {
                    throw new Refused("Use: noble ranks, noble top, noble clans, or noble undo <player>");
                }
                switch (sub) {
                    case "title" -> chooseTitle(p, args);
                    case "sparkle" -> chooseSparkle(p, args);
                    default -> status(p);
                }
            }
            default -> plugin.tell(to, "/noble shows your rank, /noble ranks all of them, /noble top the biggest donors, /noble clans the strongest clans. "
                    + "/noble title king or queen picks your titles, /noble sparkle on or off your sparks. /donate <amount> gives " + plugin.manyName() + ".");
        }
    }

    private void status(Player p) {
        UUID u = p.getUniqueId();
        if (!on()) {
            plugin.tell(p, "The pot is closed right now.");
            return;
        }
        Rank r = rank(u);
        if (r == Rank.COMMONER) {
            plugin.tell(p, "You have no noble rank yet. You gave " + plugin.money(total(u)) + " to the pot.");
        } else {
            plugin.tell(p, "You are " + aTitle(u, r) + ". You gave " + plugin.money(total(u)) + ", place " + donors.get(u).place() + " of all donors.");
            plugin.tell(p, "You get " + bonus(r) + ".");
        }
        if (r != Rank.KING) {
            plugin.tell(p, next(u, total(u), r));
        }
        Bank.Clan c = bank().clanOf(u);
        if (c != null) {
            plugin.tell(p, clanLine(c));
        }
    }

    private void chooseTitle(Player p, String[] args) {
        String w = args.length == 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!w.equals("king") && !w.equals("queen")) {
            throw new Refused("Use /noble title king for King, Prince and Baron, or /noble title queen for Queen, Princess and Baroness.");
        }
        Choice c = choices.getOrDefault(p.getUniqueId(), NONE);
        choose(p.getUniqueId(), new Choice(w.equals("queen"), c.sparkle(), c.told()));
        refresh();
        plugin.tell(p, w.equals("queen") ? "Your titles are Lady, Baroness, Countess, Duchess, Princess and Queen." : "Your titles are Knight, Baron, Earl, Duke, Prince and King.");
    }

    private void chooseSparkle(Player p, String[] args) {
        String w = args.length == 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!w.equals("on") && !w.equals("off")) {
            throw new Refused("Use /noble sparkle on, or /noble sparkle off.");
        }
        Choice c = choices.getOrDefault(p.getUniqueId(), NONE);
        choose(p.getUniqueId(), new Choice(c.second(), w.equals("on"), c.told()));
        plugin.tell(p, "Your sparks are " + w + ". Only the two highest ranks have them.");
    }

    /** For a mistake: the last donation of a player goes back to them. */
    private void undo(CommandSender to, String[] args) {
        if (!to.hasPermission("beanbank.admin")) {
            throw new Refused("Only ops can give a donation back.");
        }
        if (args.length != 2) {
            throw new Refused("Use: noble undo <player>. It gives their last donation back.");
        }
        UUID who = plugin.commands().someone(args[1]);
        long[] last = bank().one(r -> new long[] {r.getLong(1), r.getLong(2)}, "SELECT id, amount FROM donations WHERE player=? ORDER BY id DESC LIMIT 1", who);
        if (last == null) {
            throw new Refused(bank().name(who) + " never gave anything.");
        }
        bank().change(() -> {
            bank().run("DELETE FROM donations WHERE id=?", last[0]);
            bank().adjust(Bank.account(who), last[1], "DONATE", "Donation given back");
        });
        load();
        refresh();
        plugin.tell(to, bank().name(who) + " got the last donation back: " + plugin.money(last[1]) + ".");
        plugin.getLogger().info(to.getName() + " gave a donation of " + last[1] + " back to " + bank().name(who));
        Player p = Bukkit.getPlayer(who);
        if (p != null) {
            plugin.tell(p, "Your last donation came back: " + plugin.signed(last[1]) + ".");
        }
    }

    // ---- what the ranks do ---------------------------------------------

    /** After any change of ranks, clans or settings: titles, bonuses, and a word to whoever lost a place. */
    void refresh() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            refresh(p);
        }
    }

    private void refresh(Player p) {
        UUID u = p.getUniqueId();
        Rank r = on() ? rank(u) : Rank.COMMONER;
        Bank.Clan c = bank().clanOf(u);
        int strong = c == null || !on() ? 0 : powerOf(pots.getOrDefault(c.id(), 0L));
        power.put(u, strong);
        boolean show = plugin.noble().getBoolean("show-in-chat");
        put(titles, u, show && r != Rank.COMMONER ? Component.text(title(u, r) + " ", r.color) : null);
        put(stars, u, show && strong > 0 ? Component.text(" " + "★".repeat(strong), NamedTextColor.GOLD) : null);

        boolean calm = plugin.noble().getBoolean("in-wars") || !plugin.wars().inWar(p);
        bonus(p, Attribute.MAX_HEALTH, calm ? setting(r, "hearts") * 2 : 0);
        bonus(p, Attribute.SAFE_FALL_DISTANCE, calm ? setting(r, "fall-blocks") : 0);
        bonus(p, Attribute.LUCK, calm ? setting(r, "luck") : 0);
        bonus(p, Attribute.MOVEMENT_SPEED, calm ? setting(r, "speed-percent") / 100.0 : 0);

        Choice said = choices.getOrDefault(u, NONE);
        if (on() && said.told() != r.ordinal()) {
            choose(u, new Choice(said.second(), said.sparkle(), r.ordinal()));
            if (r.ordinal() < said.told()) {
                plugin.tell(p, "You are not " + aTitle(u, Rank.values()[Math.min(said.told(), Rank.KING.ordinal())]) + " any more. You are " + aTitle(u, r) + " now. " + next(u, total(u), r));
            } else {
                plugin.tell(p, "You are " + aTitle(u, r) + " now! You get " + bonus(r) + ".");
            }
        }
    }

    private static <T> void put(Map<UUID, T> map, UUID u, T value) {
        if (value == null) {
            map.remove(u);
        } else {
            map.put(u, value);
        }
    }

    /** Never saved with the player, so nothing stays behind when the plugin is taken out. */
    private void bonus(Player p, Attribute a, double amount) {
        AttributeInstance on = p.getAttribute(a);
        if (on == null) {
            return;
        }
        AttributeModifier now = on.getModifier(key);
        if (now == null ? amount == 0 : now.getAmount() == amount) {
            return;
        }
        on.removeModifier(key);
        if (amount != 0) {
            on.addTransientModifier(new AttributeModifier(key, amount,
                    a == Attribute.MOVEMENT_SPEED ? AttributeModifier.Operation.ADD_SCALAR : AttributeModifier.Operation.ADD_NUMBER));
        }
    }

    /** Every second. A respawn, a new clan or a war changes what somebody gets, so all of it is checked here. */
    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            refresh(p);
            Rank r = on() ? rank(p.getUniqueId()) : Rank.COMMONER;
            if (r.compareTo(Rank.PRINCE) >= 0 && plugin.noble().getBoolean("sparkle") && choices.getOrDefault(p.getUniqueId(), NONE).sparkle()
                    && BeanBankPlugin.plays(p) && !p.isDead() && !p.isSneaking() && !p.isInvisible() && !plugin.wars().inWar(p)) {
                sparkle(p, r == Rank.KING ? Color.fromRGB(0xFFC832) : Color.fromRGB(0xD98CFF), r == Rank.KING ? 10 : 6);
            }
        }
    }

    private void sparkle(Player p, Color color, int points) {
        Location over = p.getLocation().add(0, p.getHeight() + 0.45, 0);
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            Location at = over.clone().add(Math.cos(angle) * 0.35, 0, Math.sin(angle) * 0.35);
            for (Player o : p.getWorld().getPlayers()) {
                if (o.canSee(p) && o.getLocation().distanceSquared(at) < 32 * 32) {
                    o.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(color, 0.7f));
                }
            }
        }
    }

    Component chatTitle(UUID u) {
        return titles.getOrDefault(u, Component.empty());
    }

    Component chatStars(UUID u) {
        return stars.getOrDefault(u, Component.empty());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity from = e.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Entity shooter ? shooter : e.getDamager();
        if (from instanceof Player p && e.getEntity() instanceof Enemy && counts(e.getEntity())) {
            e.setDamage(e.getDamage() * (1 + power.getOrDefault(p.getUniqueId(), 0) * setting("clan.damage-percent") / 100.0));
        }
    }

    private boolean counts(Entity monster) {
        // Other plugins can give a monster a tag that starts with beanbank_fair, and clan power does nothing to it.
        return monster.getScoreboardTags().stream().noneMatch(t -> t.startsWith("beanbank_fair")
                || t.startsWith("bossnights_") && !plugin.noble().getBoolean("clan.against-bosses"));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onExp(PlayerExpChangeEvent e) {
        int percent = on() ? setting(rank(e.getPlayer().getUniqueId()), "xp-percent") : 0;
        if (percent > 0 && e.getAmount() > 0) {
            // Small orbs: the part of a point is given by chance.
            double more = e.getAmount() * percent / 100.0;
            e.setAmount(e.getAmount() + (int) (more + ThreadLocalRandom.current().nextDouble()));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        try {
            refresh(p);
        } catch (BankException x) {
            plugin.report(x);
            return;
        }
        if (on() && rank(p.getUniqueId()) == Rank.KING && plugin.noble().getBoolean("announce-king")) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && rank(p.getUniqueId()) == Rank.KING) {
                    all(title(p.getUniqueId(), Rank.KING) + " " + p.getName() + " has arrived!", Rank.KING.color);
                }
            }, 40L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        power.remove(u);
        titles.remove(u);
        stars.remove(u);
    }

    /** When the plugin stops while people are online. */
    void off() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (Attribute a : List.of(Attribute.MAX_HEALTH, Attribute.SAFE_FALL_DISTANCE, Attribute.LUCK, Attribute.MOVEMENT_SPEED)) {
                bonus(p, a, 0);
            }
        }
    }
}
