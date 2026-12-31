package net.thewetty.beanbank;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Plots, homes, traded diamonds and wars, in the same file as the money so that both change in one transaction.
 * Plots are also kept in memory, because every broken or placed block asks for them.
 */
final class LandBook {

    /** Owner of land that ops set aside, such as spawn. */
    static final UUID SERVER = new UUID(0, 0);

    /** A rectangle of columns, from the bottom of the world to the top. The far corner is part of it. */
    record Area(String world, int x1, int z1, int x2, int z2) {
        static Area of(String world, int ax, int az, int bx, int bz) {
            return new Area(world, Math.min(ax, bx), Math.min(az, bz), Math.max(ax, bx), Math.max(az, bz));
        }

        long wide() {
            return (long) x2 - x1 + 1;
        }

        long deep() {
            return (long) z2 - z1 + 1;
        }

        long blocks() {
            return wide() * deep();
        }

        boolean has(int x, int z) {
            return x >= x1 && x <= x2 && z >= z1 && z <= z2;
        }

        boolean has(Location l) {
            return l.getWorld() != null && l.getWorld().getName().equals(world) && has(l.getBlockX(), l.getBlockZ());
        }

        boolean touches(Area o) {
            return world.equals(o.world) && x1 <= o.x2 && o.x1 <= x2 && z1 <= o.z2 && o.z1 <= z2;
        }

        Area grown(int by) {
            return new Area(world, x1 - by, z1 - by, x2 + by, z2 + by);
        }

        World in() {
            return Bukkit.getWorld(world);
        }
    }

    /** paid is what it cost its owner so far, name is only used for the server's own land. */
    record Plot(long id, UUID owner, Area area, long paid, boolean clan, String name, long warAt, UUID fetcher, long fetchUntil) {
        boolean server() {
            return owner.equals(SERVER);
        }
    }

    record Home(String world, double x, double y, double z, float yaw, float pitch) {
        Location at() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        static Home of(Location l) {
            return new Home(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
        }
    }

    record Swap(long at, String player, long diamonds, long beans, String note) {}

    record Flow(String kind, long sum) {}

    record Staked(long id, UUID challenger, long stake) {}

    private final Bank bank;
    private final Map<Long, Plot> plots = new TreeMap<>();
    private final Map<Long, Set<UUID>> trusted = new HashMap<>();
    private Map<String, Map<Long, List<Plot>>> byChunk = new HashMap<>();

    LandBook(Bank bank) {
        this.bank = bank;
        for (String table : List.of(
                "plots(id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, world TEXT NOT NULL, x1 INTEGER NOT NULL, z1 INTEGER NOT NULL,"
                        + " x2 INTEGER NOT NULL, z2 INTEGER NOT NULL, paid INTEGER NOT NULL, clan INTEGER NOT NULL DEFAULT 1, name TEXT,"
                        + " at INTEGER NOT NULL, war_at INTEGER NOT NULL DEFAULT 0, fetcher TEXT, fetch_until INTEGER NOT NULL DEFAULT 0)",
                "plot_trust(plot INTEGER NOT NULL, player TEXT NOT NULL, PRIMARY KEY(plot, player))",
                "homes(player TEXT PRIMARY KEY, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL)",
                "diamonds(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, day TEXT NOT NULL, player TEXT NOT NULL,"
                        + " diamonds INTEGER NOT NULL, beans INTEGER NOT NULL, note TEXT NOT NULL)",
                "wars(id INTEGER PRIMARY KEY AUTOINCREMENT, plot INTEGER NOT NULL, challenger TEXT NOT NULL, stake INTEGER NOT NULL,"
                        + " at INTEGER NOT NULL, result TEXT)",
                "war_return(player TEXT PRIMARY KEY, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL)")) {
            bank.run("CREATE TABLE IF NOT EXISTS " + table);
        }
        bank.run("CREATE INDEX IF NOT EXISTS diamonds_day ON diamonds(player, day)");
        load();
    }

    private void load() {
        plots.clear();
        trusted.clear();
        for (Plot p : bank.all(LandBook::plot, "SELECT * FROM plots")) {
            plots.put(p.id(), p);
        }
        bank.all(r -> trusted.computeIfAbsent(r.getLong(1), k -> new HashSet<>()).add(UUID.fromString(r.getString(2))), "SELECT plot, player FROM plot_trust");
        Map<String, Map<Long, List<Plot>>> next = new HashMap<>();
        for (Plot p : plots.values()) {
            Area a = p.area();
            Map<Long, List<Plot>> world = next.computeIfAbsent(a.world(), k -> new HashMap<>());
            for (int cx = a.x1() >> 4; cx <= a.x2() >> 4; cx++) {
                for (int cz = a.z1() >> 4; cz <= a.z2() >> 4; cz++) {
                    world.computeIfAbsent(key(cx, cz), k -> new ArrayList<>()).add(p);
                }
            }
        }
        byChunk = next;
    }

    /** One transaction, then the memory is read again, also when it failed. */
    void change(Runnable work) {
        try {
            bank.change(work);
        } finally {
            load();
        }
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xffffffffL;
    }

    private static Plot plot(ResultSet r) throws SQLException {
        String fetcher = r.getString("fetcher");
        return new Plot(r.getLong("id"), UUID.fromString(r.getString("owner")),
                new Area(r.getString("world"), r.getInt("x1"), r.getInt("z1"), r.getInt("x2"), r.getInt("z2")), r.getLong("paid"),
                r.getInt("clan") != 0, r.getString("name"), r.getLong("war_at"), fetcher == null ? null : UUID.fromString(fetcher), r.getLong("fetch_until"));
    }

    // ---- plots ---------------------------------------------------------

    Plot at(Block b) {
        return at(b.getWorld(), b.getX(), b.getZ());
    }

    Plot at(Location l) {
        return l == null || !l.isWorldLoaded() ? null : at(l.getWorld(), l.getBlockX(), l.getBlockZ());
    }

    Plot at(World w, int x, int z) {
        Map<Long, List<Plot>> world = byChunk.get(w.getName());
        List<Plot> here = world == null ? null : world.get(key(x >> 4, z >> 4));
        if (here != null) {
            for (Plot p : here) {
                if (p.area().has(x, z)) {
                    return p;
                }
            }
        }
        return null;
    }

    Plot get(long id) {
        return plots.get(id);
    }

    List<Plot> all() {
        return List.copyOf(plots.values());
    }

    List<Plot> of(UUID owner) {
        return plots.values().stream().filter(p -> p.owner().equals(owner)).toList();
    }

    long blocksOf(UUID owner) {
        return of(owner).stream().mapToLong(p -> p.area().blocks()).sum();
    }

    Plot touching(Area a, long except) {
        return plots.values().stream().filter(p -> p.id() != except && p.area().touches(a)).findFirst().orElse(null);
    }

    Set<UUID> trusted(Plot p) {
        return trusted.getOrDefault(p.id(), Set.of());
    }

    void add(UUID owner, Area a, long paid, String name) {
        bank.run("INSERT INTO plots(owner, world, x1, z1, x2, z2, paid, name, at) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)", owner, a.world(), a.x1(), a.z1(),
                a.x2(), a.z2(), paid, name, System.currentTimeMillis());
    }

    void resize(Plot p, Area a, long paidMore) {
        bank.run("UPDATE plots SET x1=?, z1=?, x2=?, z2=?, paid=paid+? WHERE id=?", a.x1(), a.z1(), a.x2(), a.z2(), paidMore, p.id());
    }

    void remove(Plot p) {
        bank.run("DELETE FROM plot_trust WHERE plot=?", p.id());
        if (bank.run("DELETE FROM plots WHERE id=?", p.id()) != 1) {
            throw new Refused("That land is already gone.");
        }
    }

    void setClan(Plot p, boolean on) {
        bank.run("UPDATE plots SET clan=? WHERE id=?", on ? 1 : 0, p.id());
    }

    boolean trust(Plot p, UUID player, boolean on) {
        return on ? bank.run("INSERT OR IGNORE INTO plot_trust(plot, player) VALUES(?, ?)", p.id(), player) > 0
                : bank.run("DELETE FROM plot_trust WHERE plot=? AND player=?", p.id(), player) > 0;
    }

    // ---- homes ---------------------------------------------------------

    private static Home home(ResultSet r) throws SQLException {
        return new Home(r.getString("world"), r.getDouble("x"), r.getDouble("y"), r.getDouble("z"), r.getFloat("yaw"), r.getFloat("pitch"));
    }

    Home home(UUID player) {
        return bank.one(LandBook::home, "SELECT * FROM homes WHERE player=?", player);
    }

    void setHome(UUID player, Home h) {
        put("homes", player, h);
    }

    private void put(String table, UUID player, Home h) {
        bank.run("INSERT OR REPLACE INTO " + table + "(player, world, x, y, z, yaw, pitch) VALUES(?, ?, ?, ?, ?, ?, ?)", player, h.world(), h.x(), h.y(), h.z(),
                h.yaw(), h.pitch());
    }

    // ---- diamonds ------------------------------------------------------

    void addDiamonds(UUID player, String day, long diamonds, long beans, String note) {
        bank.run("INSERT INTO diamonds(at, day, player, diamonds, beans, note) VALUES(?, ?, ?, ?, ?, ?)", System.currentTimeMillis(), day, player, diamonds, beans, note);
    }

    long diamondsToday(UUID player, String day) {
        return bank.one(r -> r.getLong(1), "SELECT COALESCE(SUM(diamonds), 0) FROM diamonds WHERE player=? AND day=? AND diamonds>0", player, day);
    }

    long diamondsInVault() {
        return bank.one(r -> r.getLong(1), "SELECT COALESCE(SUM(diamonds), 0) FROM diamonds");
    }

    long diamondsIn(long since) {
        return bank.one(r -> r.getLong(1), "SELECT COALESCE(SUM(diamonds), 0) FROM diamonds WHERE diamonds>0 AND at>=?", since);
    }

    List<Swap> swaps(int limit) {
        return bank.all(r -> new Swap(r.getLong(1), r.getString(2), r.getLong(3), r.getLong(4), r.getString(5)),
                "SELECT d.at, a.name, d.diamonds, d.beans, d.note FROM diamonds d JOIN accounts a ON a.id='player:'||d.player ORDER BY d.id DESC LIMIT ?", limit);
    }

    List<Rich> givers(int limit) {
        return bank.all(r -> new Rich(r.getString(1), r.getLong(2)),
                "SELECT a.name, SUM(d.diamonds) AS n FROM diamonds d JOIN accounts a ON a.id='player:'||d.player WHERE d.diamonds>0 GROUP BY d.player ORDER BY n DESC LIMIT ?", limit);
    }

    record Rich(String name, long amount) {}

    // ---- the whole economy ---------------------------------------------

    long beansInGame() {
        return bank.one(r -> r.getLong(1), "SELECT COALESCE(SUM(balance), 0) FROM accounts");
    }

    /** What came into the game and left it, by kind. Payments between accounts add up to nothing and are left out. */
    List<Flow> flows(long since) {
        return bank.all(r -> new Flow(r.getString(1), r.getLong(2)),
                "SELECT kind, SUM(delta) AS n FROM ledger WHERE at>=? GROUP BY kind HAVING n<>0 ORDER BY n DESC", since);
    }

    // ---- wars ----------------------------------------------------------

    long startWar(Plot p, UUID challenger, long stake) {
        bank.run("INSERT INTO wars(plot, challenger, stake, at) VALUES(?, ?, ?, ?)", p.id(), challenger, stake, System.currentTimeMillis());
        bank.run("UPDATE plots SET war_at=? WHERE id=?", System.currentTimeMillis(), p.id());
        return bank.one(r -> r.getLong(1), "SELECT MAX(id) FROM wars");
    }

    /** Ends a war once. Call it inside the change that moves the stake or the plot. */
    void endWar(long id, String result) {
        if (bank.run("UPDATE wars SET result=? WHERE id=? AND result IS NULL", result, id) != 1) {
            throw new Refused("That war is already over.");
        }
    }

    List<Staked> openWars() {
        return bank.all(r -> new Staked(r.getLong(1), UUID.fromString(r.getString(2)), r.getLong(3)), "SELECT id, challenger, stake FROM wars WHERE result IS NULL");
    }

    /** The winner gets the plot as it stands. The loser can still open the chests until the given time. */
    void handOver(Plot p, UUID to, long fetchUntil) {
        bank.run("DELETE FROM plot_trust WHERE plot=?", p.id());
        bank.run("UPDATE plots SET owner=?, clan=1, fetcher=?, fetch_until=? WHERE id=?", to, p.owner(), fetchUntil, p.id());
    }

    void setReturn(UUID player, Home from) {
        put("war_return", player, from);
    }

    Home wayBack(UUID player) {
        return bank.one(LandBook::home, "SELECT * FROM war_return WHERE player=?", player);
    }

    void forgetReturn(UUID player) {
        bank.run("DELETE FROM war_return WHERE player=?", player);
    }
}
