package net.thewetty.beanbank;

import io.papermc.paper.math.Position;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.thewetty.beanbank.LandBook.Area;
import net.thewetty.beanbank.LandBook.Plot;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Hopper;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.loot.Lootable;

/** Choosing, buying and sharing plots. Who may do what on them is decided in {@link #may}, and kept up by {@link Guard}. */
final class Land {

    private static final long PLAN_MS = 5 * 60_000;
    private static final long ALLOW_MS = 30 * 60_000;
    private static final int OUTLINE_TICKS = 400;

    /** What a player is about to buy. expands is the plot that grows, or 0 for a new one. */
    private record Plan(Area area, long expands, long at) {}

    private record Corner(String world, int x, int z) {}

    private record Friends(boolean yes, int until) {}

    private final BeanBankPlugin plugin;
    private final LandBook book;
    private final Map<UUID, Plan> plans = new HashMap<>();
    private final Map<UUID, Corner> corners = new HashMap<>();
    /** Players an op allowed to buy land with things on it. */
    private final Map<UUID, Long> allowed = new HashMap<>();
    private final Set<UUID> bypass = new HashSet<>();
    private final Map<String, Friends> friends = new HashMap<>();

    Land(BeanBankPlugin plugin, LandBook book) {
        this.plugin = plugin;
        this.book = book;
    }

    private Bank bank() {
        return plugin.bank();
    }

    private static boolean op(Player p) {
        return p.hasPermission("beanbank.admin");
    }

    // ---- who may -------------------------------------------------------

    /** Whether this player may build, open chests and so on here. */
    boolean may(Player p, Plot plot) {
        UUID u = p.getUniqueId();
        if (plot == null || plot.owner().equals(u) || bypass.contains(u) && op(p) || plot.server() && op(p)) {
            return true;
        }
        return book.trusted(plot).contains(u) || plot.clan() && sameClan(u, plot.owner());
    }

    boolean mayFetch(Player p, Plot plot) {
        return p.getUniqueId().equals(plot.fetcher()) && System.currentTimeMillis() < plot.fetchUntil();
    }

    /** Remembered for two seconds, because every block a clanmate breaks asks for it. */
    private boolean sameClan(UUID a, UUID b) {
        int now = Bukkit.getCurrentTick();
        String key = a + "/" + b;
        Friends f = friends.get(key);
        if (f == null || f.until() < now) {
            if (friends.size() > 500) {
                friends.clear();
            }
            Bank.Clan mine = bank().clanOf(a);
            Bank.Clan theirs = bank().clanOf(b);
            f = new Friends(mine != null && theirs != null && mine.id() == theirs.id(), now + 40);
            friends.put(key, f);
        }
        return f.yes();
    }

    String nameOf(Plot plot) {
        return plot.server() ? plot.name() : bank().name(plot.owner()) + "'s land";
    }

    void forget(UUID u) {
        plans.remove(u);
        corners.remove(u);
        bypass.remove(u);
    }

    // ---- prices --------------------------------------------------------

    /** What this many blocks cost when the player has "had" blocks already. */
    long price(long had, long more) {
        long total = 0;
        long at = had;
        long end = had + more;
        long each = 1;
        for (Map<?, ?> tier : plugin.land().getMapList("land.prices")) {
            long upTo = tier.get("up-to") instanceof Number n ? n.longValue() : 0;
            each = tier.get("each") instanceof Number n ? Math.max(0, n.longValue()) : each;
            if (at < end && upTo > at) {
                long n = Math.min(end, upTo) - at;
                total += n * each;
                at += n;
            }
        }
        return total + (end - at) * each;
    }

    private long extra(Player p, Plan plan) {
        long now = plan.expands() == 0 ? 0 : book.get(plan.expands()).area().blocks();
        return price(book.blocksOf(p.getUniqueId()), plan.area().blocks() - now);
    }

    // ---- /land ---------------------------------------------------------

    void command(Player p, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> about(p);
            case "size" -> plan(p, square(p, number(args, "/land size <blocks wide>, such as /land size 16")), 0);
            case "spend" -> spend(p, number(args, "/land spend <" + plugin.manyName() + ">"));
            case "corner" -> corner(p);
            case "expand" -> expand(p, number(args, "/land expand <blocks>, looking the way it should grow"));
            case "buy" -> buy(p);
            case "show" -> show(p);
            case "list" -> list(p, p.getUniqueId());
            case "trust", "untrust" -> trust(p, args, sub.equals("trust"));
            case "clan" -> clan(p, args);
            case "giveup" -> giveUp(p, args.length > 1 && args[1].equalsIgnoreCase("confirm"));
            case "bypass", "allow", "server", "remove", "all" -> {
                if (!op(p)) {
                    throw new Refused("Only ops can do that.");
                }
                admin(p, sub, args);
            }
            default -> help(p);
        }
    }

    private void help(Player p) {
        plugin.tell(p, "/land size <blocks> or /land spend <" + plugin.manyName() + "> picks a square around you, and /land corner picks your own two corners. Then /land buy.");
        plugin.tell(p, "/land show, /land list, /land expand <blocks>, /land trust <player>, /land untrust <player>, /land clan on|off, /land giveup.");
        if (op(p)) {
            plugin.tell(p, "Ops: /land all, /land server <size> <name>, /land allow <player>, /land remove, /land bypass.");
        }
    }

    private static int number(String[] args, String usage) {
        if (args.length != 2 || !args[1].replace(",", "").matches("\\d{1,7}")) {
            throw new Refused("Use: " + usage);
        }
        return Integer.parseInt(args[1].replace(",", ""));
    }

    private void about(Player p) {
        Plot here = book.at(p.getLocation());
        if (here == null) {
            plugin.tell(p, "Nobody owns the ground you are standing on.");
        } else {
            Area a = here.area();
            plugin.tell(p, "You are on " + (here.owner().equals(p.getUniqueId()) ? "your own land" : nameOf(here)) + ", " + size(a) + ". "
                    + (may(p, here) ? "You can build here." : "You can't build here."));
            if (here.owner().equals(p.getUniqueId())) {
                shares(p, here);
            }
        }
        List<Plot> mine = book.of(p.getUniqueId());
        plugin.tell(p, "You have " + (mine.isEmpty() ? "no land yet." : BeanBankPlugin.number(book.blocksOf(p.getUniqueId())) + " blocks of land in "
                + mine.size() + (mine.size() == 1 ? " plot." : " plots.")));
        long had = book.blocksOf(p.getUniqueId());
        StringBuilder prices = new StringBuilder("What a new square would cost you: ");
        for (int s : new int[] {16, 24, 32, 48}) {
            prices.append(s).append(" x ").append(s).append(" for ").append(BeanBankPlugin.number(price(had, (long) s * s))).append(s == 48 ? "." : ", ");
        }
        plugin.tell(p, prices.toString());
        plugin.tell(p, "Stand in the middle of it and type /land size 16, or /land spend 500 for as much as that buys. You see the border before you pay.");
    }

    private void shares(Player p, Plot plot) {
        String names = book.trusted(plot).stream().map(bank()::name).sorted().collect(Collectors.joining(", "));
        plugin.tell(p, (plot.clan() ? "Your clan can build here." : "Your clan can't build here.") + (names.isEmpty() ? "" : " So can " + names + "."));
    }

    /** Names for tab completion and the menu. */
    List<String> trustedHere(Player p) {
        Plot here = book.at(p.getLocation());
        return here == null || !here.owner().equals(p.getUniqueId()) ? List.of() : book.trusted(here).stream().map(bank()::name).sorted().toList();
    }

    private static String size(Area a) {
        return a.wide() + " x " + a.deep() + " blocks";
    }

    private static String where(Area a) {
        return "x " + (a.x1() + a.x2()) / 2 + ", z " + (a.z1() + a.z2()) / 2;
    }

    private Area square(Player p, long side) {
        if (side > 1000) {
            throw new Refused("That is too big.");
        }
        int x = p.getLocation().getBlockX() - (int) side / 2;
        int z = p.getLocation().getBlockZ() - (int) side / 2;
        return Area.of(p.getWorld().getName(), x, z, x + (int) side - 1, z + (int) side - 1);
    }

    private long mostLand(UUID u) {
        return plugin.land().getLong("land.most-blocks") + plugin.nobles().moreLand(u);
    }

    private void spend(Player p, long beans) {
        long had = book.blocksOf(p.getUniqueId());
        long side = 0;
        while (side < 1000 && had + (side + 1) * (side + 1) <= mostLand(p.getUniqueId()) && price(had, (side + 1) * (side + 1)) <= beans) {
            side++;
        }
        int min = plugin.land().getInt("land.smallest-side");
        if (side < min) {
            throw new Refused("The smallest square is " + min + " x " + min + " and costs you " + plugin.money(price(had, (long) min * min)) + ".");
        }
        plan(p, square(p, side), 0);
    }

    private void corner(Player p) {
        Location l = p.getLocation();
        Corner first = corners.remove(p.getUniqueId());
        if (first == null || !first.world().equals(l.getWorld().getName())) {
            corners.put(p.getUniqueId(), new Corner(l.getWorld().getName(), l.getBlockX(), l.getBlockZ()));
            plugin.tell(p, "First corner set where you stand. Walk to the opposite corner and type /land corner again.");
            return;
        }
        plan(p, Area.of(first.world(), first.x(), first.z(), l.getBlockX(), l.getBlockZ()), 0);
    }

    private void expand(Player p, int by) {
        Plot mine = mine(p);
        if (by < 1 || by > 1000) {
            throw new Refused("Use: /land expand <blocks>, looking the way it should grow");
        }
        Area a = mine.area();
        BlockFace face = p.getFacing();
        Area more = switch (face) {
            case NORTH -> new Area(a.world(), a.x1(), a.z1() - by, a.x2(), a.z2());
            case SOUTH -> new Area(a.world(), a.x1(), a.z1(), a.x2(), a.z2() + by);
            case WEST -> new Area(a.world(), a.x1() - by, a.z1(), a.x2(), a.z2());
            default -> new Area(a.world(), a.x1(), a.z1(), a.x2() + by, a.z2());
        };
        plan(p, more, mine.id());
    }

    private Plot mine(Player p) {
        Plot here = book.at(p.getLocation());
        if (here == null || !here.owner().equals(p.getUniqueId())) {
            throw new Refused("Stand on your own land for that.");
        }
        if (plugin.wars().over(here)) {
            throw new Refused("There is a war over this land. Wait until it ends.");
        }
        return here;
    }

    private void plan(Player p, Area area, long expands) {
        Plan plan = new Plan(area, expands, System.currentTimeMillis());
        checkRules(p, plan);
        checkBuilt(p, plan);
        plans.put(p.getUniqueId(), plan);
        outline(p, area, Material.GOLD_BLOCK, Material.GLOWSTONE);
        long cost = extra(p, plan);
        long have = plugin.balance(p);
        plugin.tell(p, (expands == 0 ? "This land is " : "Your land would become ") + size(area) + " and costs " + plugin.money(cost) + ". You have " + plugin.money(have)
                + ". The gold and glowstone show the border to you only.");
        if (cost > have) {
            plugin.tell(p, "You need " + plugin.money(cost - have) + " more. Quests, bosses, playing and /exchange earn " + plugin.manyName() + ".");
        } else {
            p.sendMessage(BeanBankPlugin.TAG.append(Component.text("Type /land buy or ", NamedTextColor.GRAY))
                    .append(Component.text("[click here to buy it]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/land buy"))));
        }
    }

    // ---- may it be bought ----------------------------------------------

    private void checkRules(Player p, Plan plan) {
        Area a = plan.area();
        UUID u = p.getUniqueId();
        if (!BeanBankPlugin.plays(p)) {
            throw new Refused("You can only buy land in survival mode.");
        }
        if (!plugin.land().getStringList("land.worlds").contains(a.world())) {
            throw new Refused("Land is only for sale in the Overworld.");
        }
        int min = plugin.land().getInt("land.smallest-side");
        if (a.wide() < min || a.deep() < min) {
            throw new Refused("Land must be at least " + min + " blocks on each side. This is " + size(a) + ".");
        }
        Plot old = plan.expands() == 0 ? null : book.get(plan.expands());
        if (plan.expands() != 0 && (old == null || !old.owner().equals(u) || plugin.wars().over(old))) {
            throw new Refused("That is not your land any more.");
        }
        long most = mostLand(u);
        if (book.blocksOf(u) - (old == null ? 0 : old.area().blocks()) + a.blocks() > most) {
            throw new Refused("One player can have " + BeanBankPlugin.number(most) + " blocks of land at most.");
        }
        int plots = plugin.land().getInt("land.most-plots");
        if (old == null && book.of(u).size() >= plots) {
            throw new Refused("One player can have " + plots + " plots at most. /land expand makes one bigger.");
        }
        Plot other = book.touching(a, plan.expands());
        if (other != null) {
            outline(p, other.area(), Material.REDSTONE_BLOCK, Material.REDSTONE_BLOCK);
            throw new Refused(other.owner().equals(u) ? "That runs into your own land. Use /land expand there instead."
                    : "That runs into " + nameOf(other) + ", shown in red.");
        }
    }

    /**
     * Nobody can know who built what before this plugin came, so signs of somebody living there stop a purchase: another
     * player's bed always, chests and such unless the buyer sleeps there. An op can allow it.
     */
    private void checkBuilt(Player p, Plan plan) {
        UUID u = p.getUniqueId();
        if (allowed.getOrDefault(u, 0L) > System.currentTimeMillis()) {
            return;
        }
        Area a = plan.area();
        boolean sleepsHere = plan.expands() != 0 && builtOn(a, book.get(plan.expands()).area()) == 0;
        for (OfflinePlayer o : Bukkit.getOfflinePlayers()) {
            Location bed = o.getRespawnLocation(false);
            if (bed == null || !a.has(bed)) {
                continue;
            }
            if (o.getUniqueId().equals(u)) {
                sleepsHere = true;
            } else if (!sameClan(u, o.getUniqueId()) && (plan.expands() == 0 || !book.get(plan.expands()).area().has(bed))) {
                throw new Refused("Somebody else sleeps there (" + (o.getName() == null ? "their bed" : o.getName() + "'s bed")
                        + " is inside). If this is really your place, ask an op.");
            }
        }
        if (!sleepsHere && builtOn(a, plan.expands() == 0 ? null : book.get(plan.expands()).area()) >= 2) {
            throw new Refused("Somebody has chests or other things there. If they are yours, sleep in a bed there first and try again, or ask an op.");
        }
    }

    /** Counts things players put down. Chests nobody opened yet belong to the world. */
    private int builtOn(Area a, Area except) {
        World w = a.in();
        int found = 0;
        for (int cx = a.x1() >> 4; cx <= a.x2() >> 4; cx++) {
            for (int cz = a.z1() >> 4; cz <= a.z2() >> 4; cz++) {
                for (BlockState s : w.getChunkAt(cx, cz).getTileEntities(false)) {
                    if (!a.has(s.getX(), s.getZ()) || except != null && except.has(s.getX(), s.getZ()) || s instanceof Lootable l && l.hasLootTable()) {
                        continue;
                    }
                    if (s instanceof ShulkerBox || s instanceof Hopper || s instanceof Sign || s instanceof Container c && !c.getInventory().isEmpty()
                            || s.getType() == Material.ENDER_CHEST || s.getType() == Material.BEACON || s.getType() == Material.ENCHANTING_TABLE) {
                        found++;
                    }
                }
            }
        }
        return found;
    }

    // ---- changing plots ------------------------------------------------

    private void buy(Player p) {
        UUID u = p.getUniqueId();
        Plan plan = plans.get(u);
        if (plan == null || System.currentTimeMillis() - plan.at() > PLAN_MS) {
            throw new Refused("Pick the land first: stand in the middle and type /land size 16.");
        }
        checkRules(p, plan);
        checkBuilt(p, plan);
        long cost = extra(p, plan);
        long have = plugin.balance(p);
        if (cost > have) {
            throw new Refused("That costs " + plugin.money(cost) + " and you have " + plugin.money(have) + ".");
        }
        Area a = plan.area();
        book.change(() -> {
            if (cost > 0) {
                bank().adjust(Bank.account(u), -cost, "LAND", (plan.expands() == 0 ? "Land at " : "More land at ") + where(a));
            }
            if (plan.expands() == 0) {
                book.add(u, a, cost, null);
            } else {
                book.resize(book.get(plan.expands()), a, cost);
            }
        });
        plans.remove(u);
        allowed.remove(u);
        plugin.getLogger().info("Land: " + p.getName() + " bought " + size(a) + " at " + where(a) + " for " + plugin.money(cost));
        plugin.tell(p, "It is yours! " + size(a) + ", from bedrock to the sky. Only you" + (bank().clanOf(u) == null ? "" : " and your clan")
                + " can build here or open things. You have " + plugin.money(plugin.balance(p)) + " left.");
        plugin.tell(p, "/land trust <player> lets a friend in too, and /home set makes this your home to teleport to.");
        plugin.ding(p, "minecraft:ui.toast.challenge_complete", 1f);
        if (plugin.land().getBoolean("land.announce")) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.getUniqueId().equals(u)) {
                    plugin.tell(other, p.getName() + (plan.expands() == 0 ? " bought land at " : " made their land bigger at ") + where(a) + ", " + size(a) + ".");
                }
            }
        }
    }

    private void show(Player p) {
        Plot here = book.at(p.getLocation());
        List<Plot> near = book.all().stream().filter(o -> o.area().touches(square(p, 97))).limit(12).toList();
        for (Plot o : near) {
            boolean ok = may(p, o);
            outline(p, o.area(), ok ? Material.GOLD_BLOCK : Material.REDSTONE_BLOCK, ok ? Material.GLOWSTONE : Material.REDSTONE_BLOCK);
        }
        plugin.tell(p, near.isEmpty() ? "There is no land of anybody near you." : (here == null ? "Nobody owns the spot you are on. " : "This is " + nameOf(here) + ". ")
                + "For 20 seconds you see the borders near you: gold where you can build, red where you can't.");
    }

    private void list(Player p, UUID owner) {
        List<Plot> plots = book.of(owner);
        plugin.tell(p, plots.isEmpty() ? "You have no land yet. /land size 16 starts." : "Your land:");
        for (Plot o : plots) {
            p.sendMessage(Component.text("  " + where(o.area()) + "  ", NamedTextColor.GRAY).append(Component.text(size(o.area()), NamedTextColor.GOLD)));
        }
    }

    private void trust(Player p, String[] args, boolean on) {
        if (args.length != 2) {
            throw new Refused("Use: /land " + args[0] + " <player>, standing on your land");
        }
        Plot plot = mine(p);
        UUID who = plugin.commands().someone(args[1]);
        if (who.equals(p.getUniqueId())) {
            throw new Refused("It is your own land.");
        }
        boolean[] changed = {false};
        book.change(() -> changed[0] = book.trust(plot, who, on));
        String name = bank().name(who);
        plugin.tell(p, on ? name + " can build and open chests on this land now. /land untrust " + name + " ends it."
                : !changed[0] ? name + " was not trusted here." : name + " can't build here any more."
                        + (plot.clan() && sameClan(who, p.getUniqueId()) ? " But they are in your clan, so also use /land clan off." : ""));
    }

    private void clan(Player p, String[] args) {
        Plot plot = mine(p);
        if (args.length != 2 || !List.of("on", "off").contains(args[1].toLowerCase(Locale.ROOT))) {
            throw new Refused("Use: /land clan on, or /land clan off");
        }
        boolean on = args[1].equalsIgnoreCase("on");
        book.change(() -> book.setClan(plot, on));
        plugin.tell(p, on ? "Everyone in your clan can build on this land." : "Your clan can't build on this land any more. People you trusted still can.");
    }

    private void giveUp(Player p, boolean sure) {
        Plot plot = mine(p);
        long back = plot.paid() * Math.clamp(plugin.land().getInt("land.refund-percent"), 0, 100) / 100;
        if (!sure) {
            plugin.tell(p, "Giving up this land (" + size(plot.area()) + ") gives you " + plugin.money(back)
                    + " back, and then anyone can build here. Type /land giveup confirm if you are sure.");
            return;
        }
        remove(plot, back, "Gave up land at ");
        plugin.tell(p, "The land is free again. You got " + plugin.money(back) + " back.");
    }

    private void remove(Plot plot, long back, String note) {
        book.change(() -> {
            book.remove(plot);
            if (back > 0) {
                bank().adjust(Bank.account(plot.owner()), back, "LAND", note + where(plot.area()));
            }
        });
        plugin.getLogger().info("Land: " + nameOf(plot) + " at " + where(plot.area()) + " was removed, " + plugin.money(back) + " back");
    }

    // ---- ops -----------------------------------------------------------

    private void admin(Player p, String sub, String[] args) {
        switch (sub) {
            case "bypass" -> {
                boolean on = bypass.add(p.getUniqueId());
                if (!on) {
                    bypass.remove(p.getUniqueId());
                }
                plugin.tell(p, on ? "You can build on everyone's land now, until you type /land bypass again or leave." : "Other people's land is protected from you again.");
            }
            case "allow" -> {
                if (args.length != 2) {
                    throw new Refused("Use: /land allow <player>, when they want to buy land that already has things on it");
                }
                UUID who = plugin.commands().someone(args[1]);
                allowed.put(who, System.currentTimeMillis() + ALLOW_MS);
                plugin.tell(p, bank().name(who) + " can buy one piece of land with things on it in the next 30 minutes.");
                Player there = Bukkit.getPlayer(who);
                if (there != null) {
                    plugin.tell(there, "An op says you can buy that land. Pick it again.");
                }
            }
            case "server" -> {
                if (args.length < 3 || !args[1].matches("\\d{1,4}")) {
                    throw new Refused("Use: /land server <blocks wide> <name>, such as /land server 60 Spawn");
                }
                Area a = square(p, Math.max(1, Integer.parseInt(args[1])));
                Plot other = book.touching(a, 0);
                if (other != null) {
                    throw new Refused("That runs into " + nameOf(other) + ".");
                }
                String name = String.join(" ", List.of(args).subList(2, args.length));
                book.change(() -> book.add(LandBook.SERVER, a, 0, name.substring(0, Math.min(40, name.length()))));
                outline(p, a, Material.GOLD_BLOCK, Material.GLOWSTONE);
                plugin.tell(p, name + " is protected now, " + size(a) + ". Only ops can build here.");
            }
            case "remove" -> {
                Plot here = book.at(p.getLocation());
                if (here == null) {
                    throw new Refused("Nobody owns the ground you are standing on.");
                }
                if (plugin.wars().over(here)) {
                    throw new Refused("There is a war over this land. End it first with /war stop.");
                }
                if (args.length != 2 || !args[1].equalsIgnoreCase("confirm")) {
                    plugin.tell(p, "This takes away " + nameOf(here) + " and pays back all " + plugin.money(here.paid()) + ". Type /land remove confirm.");
                    return;
                }
                remove(here, here.paid(), "An op removed land at ");
                plugin.tell(p, nameOf(here) + " is free again.");
                Player owner = Bukkit.getPlayer(here.owner());
                if (owner != null && !owner.getUniqueId().equals(p.getUniqueId())) {
                    plugin.tell(owner, "An op removed your land at " + where(here.area()) + ". You got " + plugin.money(here.paid()) + " back.");
                }
            }
            default -> {
                List<Plot> all = book.all();
                plugin.tell(p, all.isEmpty() ? "Nobody has land yet." : "All land, " + all.size() + (all.size() == 1 ? " plot:" : " plots:"));
                for (Plot o : all) {
                    p.sendMessage(Component.text("  " + nameOf(o) + "  ", NamedTextColor.GOLD)
                            .append(Component.text(where(o.area()) + "  " + size(o.area()) + (o.server() ? "" : "  paid " + BeanBankPlugin.number(o.paid())), NamedTextColor.GRAY)));
                }
            }
        }
    }

    // ---- the border ----------------------------------------------------

    /** Shows a border on the ground to one player, as blocks that are not really there. Bedrock sees it too. */
    void outline(Player to, Area a, Material corner, Material side) {
        World w = a.in();
        Player p = Bukkit.getPlayer(to.getUniqueId());
        if (w == null || p == null || !p.getWorld().equals(w)) {
            return;
        }
        Map<Position, BlockData> fake = new HashMap<>();
        List<int[]> spots = new ArrayList<>();
        for (int x = a.x1(); x <= a.x2(); x++) {
            spots.add(new int[] {x, a.z1(), Math.min(x - a.x1(), a.x2() - x)});
            spots.add(new int[] {x, a.z2(), Math.min(x - a.x1(), a.x2() - x)});
        }
        for (int z = a.z1(); z <= a.z2(); z++) {
            spots.add(new int[] {a.x1(), z, Math.min(z - a.z1(), a.z2() - z)});
            spots.add(new int[] {a.x2(), z, Math.min(z - a.z1(), a.z2() - z)});
        }
        for (int[] s : spots) {
            if ((s[2] < 2 || s[2] % 4 == 0) && w.isChunkLoaded(s[0] >> 4, s[1] >> 4)) {
                int y = w.getHighestBlockYAt(s[0], s[1], HeightMap.MOTION_BLOCKING_NO_LEAVES);
                fake.put(Position.block(s[0], y, s[1]), (s[2] < 2 ? corner : side).createBlockData());
            }
        }
        p.sendMultiBlockChange(fake);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || !p.getWorld().equals(w)) {
                return;
            }
            Map<Position, BlockData> real = new HashMap<>();
            for (Position at : fake.keySet()) {
                if (w.isChunkLoaded(at.blockX() >> 4, at.blockZ() >> 4)) {
                    real.put(at, w.getBlockData(at.blockX(), at.blockY(), at.blockZ()));
                }
            }
            p.sendMultiBlockChange(real);
        }, OUTLINE_TICKS);
    }
}
