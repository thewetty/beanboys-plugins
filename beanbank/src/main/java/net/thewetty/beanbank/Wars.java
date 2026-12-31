package net.thewetty.beanbank;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.thewetty.beanbank.LandBook.Area;
import net.thewetty.beanbank.LandBook.Home;
import net.thewetty.beanbank.LandBook.Plot;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Two clans fight over one plot, after its owner said yes. The challenger puts up beans. The winner of the fight gets
 * the plot or the beans. One war at a time. Protection of the plot goes on during the fight, and nobody loses items.
 */
final class Wars implements Listener {

    private static final long ASK_MS = 5 * 60_000;
    private static final long NO_MS = 60 * 60_000;

    private record Ask(long plot, UUID from, String fromName, long clan, String clanName, long stake, long at) {}

    private static final class War {
        long id;
        Plot plot;
        UUID challenger;
        long stake;
        long attackers;
        long defenders;
        String attackName;
        String defendName;
        int attackKills;
        int defendKills;
        boolean fighting;
        int secondsLeft;
        BossBar bar;
        final Set<UUID> seesBar = new HashSet<>();
        final Set<UUID> respawnHere = new HashSet<>();
    }

    private final BeanBankPlugin plugin;
    private final LandBook book;
    private final Land land;
    private Ask ask;
    private War war;
    private final Map<String, Long> refused = new HashMap<>();

    Wars(BeanBankPlugin plugin, LandBook book, Land land) {
        this.plugin = plugin;
        this.book = book;
        this.land = land;
        // A war that a restart or crash cut off: nobody wins, and the stake goes back.
        for (LandBook.Staked s : book.openWars()) {
            book.change(() -> {
                book.endWar(s.id(), "cut off");
                back(s.challenger(), s.stake());
            });
            plugin.getLogger().info("War " + s.id() + " was cut off by a restart. The stake of " + s.stake() + " went back.");
        }
    }

    private Bank bank() {
        return plugin.bank();
    }

    private int setting(String key) {
        return Math.max(0, plugin.land().getInt("war." + key));
    }

    private void back(UUID to, long stake) {
        if (stake > 0) {
            bank().adjust(Bank.account(to), stake, "WAR", "War stake back");
        }
    }

    boolean over(Plot p) {
        return war != null && war.plot.id() == p.id();
    }

    /** Whether this player's clan is in a war, from the moment it was accepted. */
    boolean inWar(Player p) {
        return war != null && side(p) != 0;
    }

    /** Whether this player is in the war and near the plot while the fight is on. */
    boolean fighting(Player p) {
        return war != null && war.fighting && side(p) != 0 && zone(war).has(p.getLocation());
    }

    private Area zone(War w) {
        return w.plot.area().grown(setting("around"));
    }

    /** 1 for the challenger's clan, -1 for the owner's, 0 for everyone else. */
    private int side(Player p) {
        Bank.Clan c = bank().clanOf(p.getUniqueId());
        return c == null || war == null ? 0 : c.id() == war.attackers ? 1 : c.id() == war.defenders ? -1 : 0;
    }

    // ---- /war ----------------------------------------------------------

    void command(Player p, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> status(p);
            case "challenge" -> challenge(p, args.length > 1 && args[1].equalsIgnoreCase("confirm"));
            case "accept" -> accept(p);
            case "decline" -> decline(p);
            case "join" -> join(p);
            case "stop" -> {
                if (!p.hasPermission("beanbank.admin")) {
                    throw new Refused("Only ops can stop a war.");
                }
                if (war == null) {
                    throw new Refused("There is no war right now.");
                }
                end("An op stopped the war. Everything stays as it was.", 0);
            }
            default -> plugin.tell(p, "/war challenge on another clan's land asks its owner for a war. They answer with /war accept or /war decline. /war join takes you to the fight.");
        }
    }

    private void status(Player p) {
        if (war != null) {
            plugin.tell(p, war.attackName + " against " + war.defendName + " for " + land.nameOf(war.plot) + " at " + where(war.plot) + ". "
                    + (war.fighting ? "It is " + war.attackKills + " to " + war.defendKills + ", with " + clock(war.secondsLeft) + " left." : "The fight starts in " + clock(war.secondsLeft) + "."));
            if (side(p) != 0) {
                plugin.tell(p, "Your clan is in it! /war join takes you there.");
            }
            return;
        }
        Ask a = open();
        if (a != null && isOwner(p, a)) {
            plugin.tell(p, "The clan " + a.clanName() + " wants a war for your land at " + where(book.get(a.plot())) + ". /war accept or /war decline.");
            return;
        }
        plugin.tell(p, "There is no war right now. Stand on another clan's land and type /war challenge. It only happens when the owner says yes.");
    }

    private Ask open() {
        if (ask != null && (System.currentTimeMillis() - ask.at() > ASK_MS || book.get(ask.plot()) == null)) {
            ask = null;
        }
        return ask;
    }

    private boolean isOwner(Player p, Ask a) {
        return book.get(a.plot()).owner().equals(p.getUniqueId());
    }

    private static String where(Plot p) {
        Area a = p.area();
        return "x " + (a.x1() + a.x2()) / 2 + ", z " + (a.z1() + a.z2()) / 2;
    }

    private static String clock(int seconds) {
        return seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60);
    }

    private long stake(Plot p) {
        return land.price(0, p.area().blocks()) * setting("stake-percent") / 100;
    }

    /** Everything that must be true when asking and again when accepting. */
    private Bank.Clan[] sides(Plot plot, UUID challenger) {
        if (!plugin.land().getBoolean("war.enabled")) {
            throw new Refused("Wars are switched off on this server.");
        }
        if (war != null) {
            throw new Refused("There is already a war. Wait until it is over.");
        }
        if (plot == null || plot.server()) {
            throw new Refused("Stand on another clan's land for that.");
        }
        Bank.Clan mine = bank().clanOf(challenger);
        Bank.Clan theirs = bank().clanOf(plot.owner());
        if (mine == null) {
            throw new Refused("Only clans go to war. Start one with /clan create <name>.");
        }
        if (theirs == null) {
            throw new Refused(bank().name(plot.owner()) + " is not in a clan, and only clans go to war.");
        }
        if (mine.id() == theirs.id()) {
            throw new Refused("That land belongs to your own clan.");
        }
        long days = setting("days-between");
        if (plot.warAt() > 0 && System.currentTimeMillis() - plot.warAt() < days * 86_400_000L) {
            throw new Refused("There was a war over this land not long ago. It needs " + days + " days of peace in between.");
        }
        long stake = stake(plot);
        if (bank().balance(Bank.account(challenger)) < stake) {
            throw new Refused("The one who challenges puts up " + plugin.money(stake) + " for this land, and does not have that.");
        }
        return new Bank.Clan[] {mine, theirs};
    }

    private void challenge(Player p, boolean sure) {
        Plot plot = book.at(p.getLocation());
        UUID u = p.getUniqueId();
        Bank.Clan[] c = sides(plot, u);
        if (!c[0].leader().equals(u)) {
            throw new Refused("Only the leader of your clan, " + bank().name(c[0].leader()) + ", can start a war.");
        }
        if (open() != null) {
            throw new Refused("Somebody was just challenged. Wait for the answer, 5 minutes at most.");
        }
        String key = c[0].id() + "/" + plot.id();
        if (System.currentTimeMillis() - refused.getOrDefault(key, 0L) < NO_MS) {
            throw new Refused("They said no. You can ask again an hour after that.");
        }
        Player owner = Bukkit.getPlayer(plot.owner());
        if (owner == null) {
            throw new Refused(bank().name(plot.owner()) + " has to be online to say yes.");
        }
        long stake = stake(plot);
        if (!sure) {
            plugin.tell(p, "You put up " + plugin.money(stake) + ". If you win, you get this land with everything on it, and your " + plugin.manyName()
                    + " back. If you lose, " + bank().name(plot.owner()) + " gets them. Type /war challenge confirm to ask.");
            return;
        }
        ask = new Ask(plot.id(), u, p.getName(), c[0].id(), c[0].name(), stake, System.currentTimeMillis());
        plugin.tell(p, "You challenged " + c[1].name() + ". Nothing is paid until " + owner.getName() + " says yes.");
        plugin.tell(owner, "The clan " + c[0].name() + " (" + online(c[0]) + " online) challenges you to a war for your land at " + where(plot) + ", " + plot.area().wide() + " x " + plot.area().deep() + "!");
        plugin.tell(owner, "If your clan (" + online(c[1]) + " online) wins, you get " + plugin.money(stake) + ". If you lose, the land and everything built on it is theirs. You can say no, and nothing happens.");
        owner.sendMessage(BeanBankPlugin.TAG.append(Component.text("/war accept", NamedTextColor.RED).clickEvent(ClickEvent.suggestCommand("/war accept")))
                .append(Component.text("   or   ", NamedTextColor.GRAY)).append(Component.text("/war decline", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/war decline")))
                .append(Component.text("   within 5 minutes.", NamedTextColor.GRAY)));
        plugin.ding(owner, "minecraft:event.raid.horn", 1f);
    }

    private long online(Bank.Clan c) {
        return bank().members(c).stream().filter(m -> Bukkit.getPlayer(m.id()) != null).count();
    }

    private Ask mine(Player p) {
        Ask a = open();
        if (a == null || !isOwner(p, a)) {
            throw new Refused("Nobody is asking you for a war. Only the owner of the land can answer.");
        }
        return a;
    }

    private void decline(Player p) {
        Ask a = mine(p);
        ask = null;
        refused.put(a.clan() + "/" + a.plot(), System.currentTimeMillis());
        plugin.tell(p, "You said no. Your land stays yours.");
        Player from = Bukkit.getPlayer(a.from());
        if (from != null) {
            plugin.tell(from, p.getName() + " said no to the war. Nothing was paid.");
        }
    }

    private void accept(Player p) {
        Ask a = mine(p);
        Plot plot = book.get(a.plot());
        ask = null;
        Player from = Bukkit.getPlayer(a.from());
        if (from == null) {
            throw new Refused(a.fromName() + " is not here any more, so there is no war.");
        }
        Bank.Clan[] c = sides(plot, a.from());
        if (c[0].id() != a.clan() || !c[0].leader().equals(a.from()) || stake(plot) != a.stake()) {
            throw new Refused("Something changed since they asked. They have to ask again.");
        }
        War w = new War();
        book.change(() -> {
            if (a.stake() > 0) {
                bank().adjust(Bank.account(a.from()), -a.stake(), "WAR", "War stake for " + bank().name(plot.owner()) + "'s land");
            }
            w.id = book.startWar(plot, a.from(), a.stake());
        });
        w.plot = book.get(plot.id());
        w.challenger = a.from();
        w.stake = a.stake();
        w.attackers = c[0].id();
        w.defenders = c[1].id();
        w.attackName = c[0].name();
        w.defendName = c[1].name();
        w.secondsLeft = Math.max(5, setting("ready-minutes") * 60);
        w.bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        war = w;
        plugin.getLogger().info("War " + w.id + ": " + w.attackName + " against " + w.defendName + " for plot " + plot.id() + ", stake " + w.stake);
        all("WAR! " + w.attackName + " fights " + w.defendName + " for the land at " + where(plot) + ". It starts in " + clock(w.secondsLeft) + ".");
        clans("Type /war join to be taken there. You keep your items when you die in it, and you are brought back afterwards. First to "
                + Math.max(1, setting("kills-to-win")) + " wins, or the most when the time is up.");
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (side(o) != 0) {
                plugin.ding(o, "minecraft:event.raid.horn", 1f);
            }
        }
    }

    private void all(String line) {
        Bukkit.getOnlinePlayers().forEach(o -> plugin.tell(o, line));
    }

    private void clans(String line) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (side(o) != 0) {
                plugin.tell(o, line);
            }
        }
    }

    // ---- getting there and back ----------------------------------------

    private void join(Player asked) {
        Player p = Bukkit.getPlayer(asked.getUniqueId());
        if (war == null || side(p) == 0) {
            throw new Refused("Your clan is not in a war right now.");
        }
        if (!BeanBankPlugin.plays(p) || p.isDead() || p.isInsideVehicle()) {
            throw new Refused("You have to be on foot, in survival mode.");
        }
        if (zone(war).has(p.getLocation())) {
            throw new Refused("You are already there.");
        }
        War w = war;
        Location spot = edge(w, side(p));
        if (spot == null) {
            throw new Refused("There is no safe place beside that land. You have to walk: " + where(w.plot) + ".");
        }
        Home from = Home.of(p.getLocation());
        plugin.homes().travel(p, spot, ok -> plugin.tell(p, ok ? "Good luck! You are brought back when it is over." : "That did not work. Try again."),
                () -> {
                    if (war != w) {
                        throw new Refused("The war is over.");
                    }
                    if (book.wayBack(p.getUniqueId()) == null) {
                        book.setReturn(p.getUniqueId(), from);
                    }
                }, () -> book.forgetReturn(p.getUniqueId()));
    }

    /** A safe spot just outside the plot: the challengers on one side, the owners on the other. */
    private Location edge(War w, int side) {
        Area a = w.plot.area();
        World world = a.in();
        if (world == null) {
            return null;
        }
        int midZ = (a.z1() + a.z2()) / 2;
        for (int out = 4; out <= 16; out += 4) {
            for (int along = 0; along <= 24; along += 4) {
                for (int sign : along == 0 ? new int[] {1} : new int[] {1, -1}) {
                    int x = side > 0 ? a.x1() - out : a.x2() + out;
                    int z = midZ + sign * along;
                    int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
                    Location l = new Location(world, x + 0.5, y, z + 0.5, side > 0 ? -90 : 90, 0);
                    if (!l.getBlock().getRelative(0, -1, 0).isLiquid() && Homes.safe(l)) {
                        return l;
                    }
                }
            }
        }
        return null;
    }

    private void bringBack(Player p) {
        Home h = book.wayBack(p.getUniqueId());
        if (h == null || p.isDead()) {
            return;
        }
        Location to = h.at();
        if (to == null) {
            book.forgetReturn(p.getUniqueId());
            return;
        }
        // Forgotten only after it worked, so a crash or a dead player gets another try on joining.
        p.leaveVehicle();
        p.teleportAsync(to).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (ok) {
                p.setFallDistance(0);
                book.forgetReturn(p.getUniqueId());
                plugin.tell(p, "You are back where you were.");
            }
        }));
    }

    // ---- the fight -----------------------------------------------------

    /** Every second. */
    void tick() {
        War w = war;
        if (w == null) {
            return;
        }
        w.secondsLeft--;
        if (!w.fighting) {
            if (w.secondsLeft <= 0) {
                w.fighting = true;
                w.secondsLeft = Math.max(10, setting("fight-minutes") * 60);
                clans("FIGHT! Defeat the other clan within " + setting("around") + " blocks of the land.");
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (side(o) != 0) {
                        plugin.ding(o, "minecraft:event.raid.horn", 1.2f);
                    }
                }
            } else if (w.secondsLeft == 60 || w.secondsLeft == 10) {
                clans("The war starts in " + w.secondsLeft + " seconds. /war join takes you there.");
            }
        } else if (w.secondsLeft <= 0) {
            if (w.attackKills == w.defendKills) {
                end("The war for the land at " + where(w.plot) + " ended in a draw. Everything stays as it was.", 0);
            } else {
                win(w.attackKills > w.defendKills ? 1 : -1);
            }
            return;
        }
        int full = Math.max(1, w.fighting ? setting("fight-minutes") * 60 : setting("ready-minutes") * 60);
        w.bar.name(Component.text(w.fighting ? w.attackName + "  " + w.attackKills + " : " + w.defendKills + "  " + w.defendName + "   " + clock(w.secondsLeft)
                : "War in " + clock(w.secondsLeft) + "  " + w.attackName + " against " + w.defendName));
        w.bar.progress(Math.clamp((float) w.secondsLeft / full, 0f, 1f));
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (side(o) != 0 || zone(w).has(o.getLocation())) {
                if (w.seesBar.add(o.getUniqueId())) {
                    o.showBossBar(w.bar);
                }
            } else if (w.seesBar.remove(o.getUniqueId())) {
                o.hideBossBar(w.bar);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        Player dead = e.getPlayer();
        if (!fighting(dead)) {
            return;
        }
        War w = war;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        w.respawnHere.add(dead.getUniqueId());
        Player killer = dead.getKiller();
        if (killer == null || killer.equals(dead) || side(killer) != -side(dead)) {
            return;
        }
        if (side(killer) > 0) {
            w.attackKills++;
        } else {
            w.defendKills++;
        }
        clans(killer.getName() + " got " + dead.getName() + ". " + w.attackName + " " + w.attackKills + " : " + w.defendKills + " " + w.defendName);
        int need = Math.max(1, setting("kills-to-win"));
        if (w.attackKills >= need || w.defendKills >= need) {
            int winner = w.attackKills >= need ? 1 : -1;
            // Not in the middle of a death.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (war == w) {
                    win(winner);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        War w = war;
        if (w != null && w.respawnHere.remove(p.getUniqueId()) && side(p) != 0) {
            Location spot = edge(w, side(p));
            if (spot != null) {
                if (book.wayBack(p.getUniqueId()) == null) {
                    // They walked here, so their own respawn point is where they would have gone.
                    book.setReturn(p.getUniqueId(), Home.of(e.getRespawnLocation()));
                }
                e.setRespawnLocation(spot);
                Bukkit.getScheduler().runTask(plugin, () -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 4, true, false)));
            }
        } else if (w == null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> returnLater(p), 10L);
        }
    }

    private void returnLater(Player p) {
        try {
            if (p.isOnline() && war == null) {
                bringBack(p);
            }
        } catch (BankException x) {
            plugin.report(x);
        }
    }

    private void win(int side) {
        War w = war;
        String score = Math.max(w.attackKills, w.defendKills) + " to " + Math.min(w.attackKills, w.defendKills);
        if (side > 0) {
            end(w.attackName + " won the war " + score + "! The land at " + where(w.plot) + " belongs to " + bank().name(w.challenger) + " now.", 1);
        } else {
            end(w.defendName + " defended their land at " + where(w.plot) + " and won " + score + "! " + bank().name(w.plot.owner()) + " gets " + plugin.money(w.stake) + ".", -1);
        }
    }

    /** side: 1 the challenger won, -1 the owner won, 0 nobody. */
    private void end(String line, int side) {
        War w = war;
        UUID owner = w.plot.owner();
        long until = System.currentTimeMillis() + setting("fetch-hours") * 3_600_000L;
        book.change(() -> {
            book.endWar(w.id, side > 0 ? "attackers" : side < 0 ? "defenders" : "nobody");
            if (side < 0 && w.stake > 0) {
                bank().adjust(Bank.account(owner), w.stake, "WAR", "Won the war for your land");
            } else {
                back(w.challenger, w.stake);
            }
            if (side > 0) {
                book.handOver(w.plot, w.challenger, until);
            }
        });
        plugin.getLogger().info("War " + w.id + " over: " + line);
        all(line);
        if (side > 0 && Bukkit.getPlayer(owner) != null && setting("fetch-hours") > 0) {
            plugin.tell(Bukkit.getPlayer(owner), "You can still open the chests there for " + setting("fetch-hours") + " hours, to fetch your things.");
        }
        List<Player> here = new ArrayList<>(Bukkit.getOnlinePlayers());
        here.forEach(o -> o.hideBossBar(w.bar));
        war = null;
        // A moment to look around first.
        Bukkit.getScheduler().runTaskLater(plugin, () -> here.forEach(this::returnLater), 200L);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent e) {
        if (war == null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> returnLater(e.getPlayer()), 20L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (war != null) {
            war.seesBar.remove(e.getPlayer().getUniqueId());
        }
    }

    void hideBars() {
        if (war != null) {
            Bukkit.getOnlinePlayers().forEach(o -> o.hideBossBar(war.bar));
        }
    }
}
