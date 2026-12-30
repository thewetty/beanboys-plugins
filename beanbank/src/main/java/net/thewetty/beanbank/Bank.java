package net.thewetty.beanbank;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * All money and clans, in one SQLite file. Every change is one transaction that is on the disk before the
 * method returns, and every change of a balance has a line in the ledger. Used from the main thread only.
 */
final class Bank implements AutoCloseable {

    static final long MAX = 1_000_000_000_000L;

    record Entry(long id, long at, long delta, long balance, String kind, String note) {}

    record Clan(long id, String name, UUID leader, boolean leaderOnly) {
        String account() {
            return "clan:" + id;
        }
    }

    record Member(UUID id, String name) {}

    record Rich(String name, long balance) {}

    /** Items one player gives up and receives in a trade. It stays open until the player's own file has it. */
    record Delivery(String id, UUID player, List<Integer> slots, byte[] take, byte[] give) {}

    /** A stack for sale. Its price and contents never change, so what a buyer sees is what they get. */
    record Listing(long id, UUID seller, String sellerName, byte[] item, long price, long at) {}

    record Day(int minutes, int kills, boolean bonus) {}

    private final Connection db;
    private boolean inside;

    Bank(Path file) throws SQLException {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("this server has no SQLite driver", e);
        }
        db = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try (Statement s = db.createStatement()) {
            // No WAL: between changes the one .db file is complete, so any copy or backup of it works.
            s.execute("PRAGMA journal_mode=DELETE");
            s.execute("PRAGMA synchronous=EXTRA");
            s.execute("PRAGMA busy_timeout=3000");
            try (ResultSet r = s.executeQuery("PRAGMA quick_check")) {
                if (!r.next() || !"ok".equals(r.getString(1))) {
                    throw new SQLException("the file is damaged: " + r.getString(1));
                }
            }
            for (String table : List.of(
                    "accounts(id TEXT PRIMARY KEY, name TEXT NOT NULL COLLATE NOCASE, balance INTEGER NOT NULL DEFAULT 0"
                            + " CHECK(typeof(balance)='integer' AND balance BETWEEN 0 AND " + MAX + "), seen INTEGER NOT NULL DEFAULT 0)",
                    "ledger(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, account TEXT NOT NULL, delta INTEGER NOT NULL,"
                            + " balance INTEGER NOT NULL, kind TEXT NOT NULL, note TEXT NOT NULL)",
                    "payouts(id TEXT NOT NULL, account TEXT NOT NULL, PRIMARY KEY(id, account))",
                    "clans(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE, leader TEXT NOT NULL,"
                            + " leader_only INTEGER NOT NULL DEFAULT 0)",
                    "members(player TEXT PRIMARY KEY, clan INTEGER NOT NULL, joined INTEGER NOT NULL)",
                    "invites(clan INTEGER NOT NULL, player TEXT NOT NULL, PRIMARY KEY(clan, player))",
                    "deliveries(id TEXT PRIMARY KEY, player TEXT NOT NULL, slots TEXT NOT NULL, take BLOB NOT NULL, give BLOB NOT NULL,"
                            + " at INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0)",
                    "listings(id INTEGER PRIMARY KEY AUTOINCREMENT, seller TEXT NOT NULL, item BLOB NOT NULL, words TEXT NOT NULL,"
                            + " price INTEGER NOT NULL CHECK(price>0), at INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'open', buyer TEXT)",
                    "daily(player TEXT NOT NULL, day TEXT NOT NULL, minutes INTEGER NOT NULL, kills INTEGER NOT NULL,"
                            + " bonus INTEGER NOT NULL, PRIMARY KEY(player, day))")) {
                s.execute("CREATE TABLE IF NOT EXISTS " + table);
            }
            s.execute("CREATE INDEX IF NOT EXISTS ledger_account ON ledger(account, id)");
            s.execute("CREATE INDEX IF NOT EXISTS listings_open ON listings(state, seller)");
            s.execute("CREATE INDEX IF NOT EXISTS deliveries_open ON deliveries(player, done)");
        } catch (SQLException e) {
            db.close();
            throw e;
        }
    }

    @Override
    public void close() throws SQLException {
        db.close();
    }

    // ---- plumbing ------------------------------------------------------

    private interface Reader<T> {
        T read(ResultSet r) throws SQLException;
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        PreparedStatement s = db.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) {
            s.setObject(i + 1, args[i] instanceof UUID u ? u.toString() : args[i]);
        }
        return s;
    }

    private int run(String sql, Object... args) {
        try (PreparedStatement s = prepare(sql, args)) {
            return s.executeUpdate();
        } catch (SQLException e) {
            throw new BankException(e.getMessage(), e);
        }
    }

    private <T> List<T> all(Reader<T> reader, String sql, Object... args) {
        try (PreparedStatement s = prepare(sql, args); ResultSet r = s.executeQuery()) {
            List<T> out = new ArrayList<>();
            while (r.next()) {
                out.add(reader.read(r));
            }
            return out;
        } catch (SQLException e) {
            throw new BankException(e.getMessage(), e);
        }
    }

    private <T> T one(Reader<T> reader, String sql, Object... args) {
        List<T> found = all(reader, sql, args);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** Runs a change completely or not at all. Changes inside a change join the outer one. */
    <T> T change(Supplier<T> work) {
        if (inside) {
            return work.get();
        }
        inside = true;
        try {
            db.setAutoCommit(false);
            T result = work.get();
            db.commit();
            return result;
        } catch (SQLException e) {
            undo();
            throw new BankException(e.getMessage(), e);
        } catch (RuntimeException | Error e) {
            undo();
            throw e;
        } finally {
            inside = false;
            try {
                db.setAutoCommit(true);
            } catch (SQLException e) {
                // The next change fails with the same problem and reports it.
            }
        }
    }

    void change(Runnable work) {
        change(() -> {
            work.run();
            return null;
        });
    }

    private void undo() {
        try {
            db.rollback();
        } catch (SQLException e) {
            // SQLite rolls back by itself when the file is next opened.
        }
    }

    // ---- accounts ------------------------------------------------------

    static String account(UUID player) {
        return "player:" + player;
    }

    boolean hasAccount(UUID player) {
        return one(r -> 1, "SELECT 1 FROM accounts WHERE id=?", account(player)) != null;
    }

    /** Opens an account on the first call and keeps the player's name up to date. */
    void meet(UUID player, String name, long startingMoney) {
        String id = account(player);
        String known = one(r -> r.getString(1), "SELECT name FROM accounts WHERE id=?", id);
        if (name.equals(known)) {
            return;
        }
        change(() -> {
            // Someone else had this name before: "/pay name" must never reach the old owner.
            run("UPDATE accounts SET name=name||' (old name)' WHERE name=? AND id<>? AND id LIKE 'player:%'", name, id);
            if (known == null) {
                run("INSERT INTO accounts(id, name) VALUES(?, ?)", id, name);
                if (startingMoney > 0) {
                    post(id, startingMoney, "START", "Welcome");
                }
            } else {
                run("UPDATE accounts SET name=? WHERE id=?", name, id);
            }
        });
    }

    UUID find(String name) {
        String id = one(r -> r.getString(1), "SELECT id FROM accounts WHERE name=? AND id LIKE 'player:%'", name);
        return id == null ? null : UUID.fromString(id.substring(7));
    }

    String name(UUID player) {
        String n = one(r -> r.getString(1), "SELECT name FROM accounts WHERE id=?", account(player));
        return n == null ? "someone" : n;
    }

    long balance(String account) {
        Long b = one(r -> r.getLong(1), "SELECT balance FROM accounts WHERE id=?", account);
        return b == null ? 0 : b;
    }

    /** Every balance change goes through here, except the daily EARN line, which earned() extends. */
    private void post(String account, long delta, String kind, String note) {
        Long now = one(r -> r.getLong(1), "SELECT balance FROM accounts WHERE id=?", account);
        if (now == null) {
            throw new Refused("That account does not exist.");
        }
        if (delta == Long.MIN_VALUE || now + delta < 0) {
            throw new Refused("There is not enough money.");
        }
        if (delta > MAX || now + delta > MAX) {
            throw new Refused("That is more money than an account can hold.");
        }
        run("UPDATE accounts SET balance=? WHERE id=?", now + delta, account);
        run("INSERT INTO ledger(at, account, delta, balance, kind, note) VALUES(?, ?, ?, ?, ?, ?)",
                System.currentTimeMillis(), account, delta, now + delta, kind, note);
    }

    void move(String from, String to, long amount, String kind, String noteFrom, String noteTo) {
        if (amount < 1) {
            throw new Refused("The amount must be at least 1.");
        }
        if (from.equals(to)) {
            throw new Refused("That would go back to the same account.");
        }
        change(() -> {
            post(from, -amount, kind, noteFrom);
            post(to, amount, kind, noteTo);
        });
    }

    /** New money, or money taken out of the game when delta is negative. */
    void adjust(String account, long delta, String kind, String note) {
        change(() -> post(account, delta, kind, note));
    }

    /** Pays once per id and player. False when it was already paid. */
    boolean payout(String payoutId, UUID player, long amount, String note) {
        return change(() -> {
            if (run("INSERT OR IGNORE INTO payouts(id, account) VALUES(?, ?)", payoutId, account(player)) == 0) {
                return false;
            }
            post(account(player), amount, "REWARD", note);
            return true;
        });
    }

    List<Entry> entries(String account, int limit) {
        return all(Bank::entry, "SELECT * FROM ledger WHERE account=? ORDER BY id DESC LIMIT ?", account, limit);
    }

    private static Entry entry(ResultSet r) throws SQLException {
        return new Entry(r.getLong("id"), r.getLong("at"), r.getLong("delta"), r.getLong("balance"), r.getString("kind"), r.getString("note"));
    }

    /** What others did to this player's money while they were away. */
    List<Entry> unseen(UUID player) {
        return all(Bank::entry, "SELECT * FROM ledger WHERE account=? AND id>(SELECT seen FROM accounts WHERE id=?)"
                + " AND kind IN ('PAY', 'REWARD', 'CLAN', 'ADMIN', 'MARKET') ORDER BY id", account(player), account(player));
    }

    void markSeen(UUID player) {
        run("UPDATE accounts SET seen=(SELECT COALESCE(MAX(id), 0) FROM ledger) WHERE id=?", account(player));
    }

    List<Rich> richest(int limit) {
        return all(r -> new Rich(r.getString(1), r.getLong(2)),
                "SELECT name, balance FROM accounts WHERE id LIKE 'player:%' ORDER BY balance DESC, name LIMIT ?", limit);
    }

    /** Accounts whose balance is not the sum of their ledger lines. Always empty unless something is badly wrong. */
    List<String> mistakes() {
        return all(r -> r.getString(1) + " has " + r.getLong(2) + " but the ledger says " + r.getLong(3),
                "SELECT a.name, a.balance, COALESCE((SELECT SUM(delta) FROM ledger l WHERE l.account=a.id), 0) AS total"
                        + " FROM accounts a WHERE a.balance<>total");
    }

    // ---- earning by playing --------------------------------------------

    Day day(UUID player, String day) {
        Day d = one(r -> new Day(r.getInt(1), r.getInt(2), r.getInt(3) != 0),
                "SELECT minutes, kills, bonus FROM daily WHERE player=? AND day=?", player, day);
        return d == null ? new Day(0, 0, false) : d;
    }

    /** Saves the day's counters together with the money they earned. */
    void earned(UUID player, String day, Day now, long amount) {
        change(() -> {
            run("INSERT OR REPLACE INTO daily(player, day, minutes, kills, bonus) VALUES(?, ?, ?, ?, ?)",
                    player, day, now.minutes(), now.kills(), now.bonus() ? 1 : 0);
            if (amount <= 0) {
                return;
            }
            String account = account(player);
            String note = "Playing on " + day;
            Entry last = one(Bank::entry, "SELECT * FROM ledger WHERE account=? ORDER BY id DESC LIMIT 1", account);
            if (last != null && last.kind().equals("EARN") && last.note().equals(note) && last.balance() + amount <= MAX) {
                // One line a day instead of one a minute.
                run("UPDATE accounts SET balance=balance+? WHERE id=?", amount, account);
                run("UPDATE ledger SET delta=delta+?, balance=balance+?, at=? WHERE id=?",
                        amount, amount, System.currentTimeMillis(), last.id());
            } else {
                post(account, Math.min(amount, MAX - balance(account)), "EARN", note);
            }
        });
    }

    // ---- clans ---------------------------------------------------------

    private static final String CLAN = "SELECT c.id, c.name, c.leader, c.leader_only FROM clans c ";

    private static Clan readClan(ResultSet r) throws SQLException {
        return new Clan(r.getLong(1), r.getString(2), UUID.fromString(r.getString(3)), r.getInt(4) != 0);
    }

    Clan clanOf(UUID player) {
        return one(Bank::readClan, CLAN + "JOIN members m ON m.clan=c.id WHERE m.player=?", player);
    }

    Clan clan(String name) {
        return one(Bank::readClan, CLAN + "WHERE c.name=?", name);
    }

    List<Clan> clans() {
        return all(Bank::readClan, CLAN + "ORDER BY c.name");
    }

    List<Member> members(Clan c) {
        return all(r -> new Member(UUID.fromString(r.getString(1)), r.getString(2)),
                "SELECT m.player, a.name FROM members m JOIN accounts a ON a.id='player:'||m.player WHERE m.clan=? ORDER BY m.joined, a.name", c.id());
    }

    void createClan(UUID leader, String name, long price) {
        change(() -> {
            if (clanOf(leader) != null) {
                throw new Refused("You are already in a clan. Leave it first with /clan leave.");
            }
            if (clan(name) != null) {
                throw new Refused("There is already a clan called " + name + ".");
            }
            if (price > 0) {
                post(account(leader), -price, "CLAN", "Started the clan " + name);
            }
            run("INSERT INTO clans(name, leader) VALUES(?, ?)", name, leader);
            Clan c = clan(name);
            run("INSERT INTO accounts(id, name) VALUES(?, ?)", c.account(), "clan " + name);
            run("INSERT INTO members(player, clan, joined) VALUES(?, ?, ?)", leader, c.id(), System.currentTimeMillis());
        });
    }

    void invite(Clan c, UUID player) {
        run("INSERT OR IGNORE INTO invites(clan, player) VALUES(?, ?)", c.id(), player);
    }

    List<Clan> invites(UUID player) {
        return all(Bank::readClan, CLAN + "JOIN invites i ON i.clan=c.id WHERE i.player=? ORDER BY c.name", player);
    }

    void join(Clan c, UUID player) {
        change(() -> {
            if (clanOf(player) != null) {
                throw new Refused("You are already in a clan. Leave it first with /clan leave.");
            }
            if (run("DELETE FROM invites WHERE clan=? AND player=?", c.id(), player) == 0) {
                throw new Refused("You have no invitation from " + c.name() + ".");
            }
            run("INSERT INTO members(player, clan, joined) VALUES(?, ?, ?)", player, c.id(), System.currentTimeMillis());
        });
    }

    void removeMember(Clan c, UUID player) {
        run("DELETE FROM members WHERE clan=? AND player=?", c.id(), player);
    }

    void setLeader(Clan c, UUID player) {
        run("UPDATE clans SET leader=? WHERE id=?", player, c.id());
    }

    void setLeaderOnly(Clan c, boolean leaderOnly) {
        run("UPDATE clans SET leader_only=? WHERE id=?", leaderOnly ? 1 : 0, c.id());
    }

    /** Ends a clan. What is in the vault is split evenly, and the leader gets what can't be split. */
    void disband(Clan c) {
        change(() -> {
            List<Member> members = members(c);
            long money = balance(c.account());
            if (money > 0) {
                long share = money / members.size();
                long extra = money % members.size();
                for (Member m : members) {
                    long part = share + (m.id().equals(c.leader()) ? extra : 0);
                    if (part > 0) {
                        move(c.account(), account(m.id()), part, "CLAN", "The clan ended: " + m.name(), "Your share when " + c.name() + " ended");
                    }
                }
            }
            run("DELETE FROM members WHERE clan=?", c.id());
            run("DELETE FROM invites WHERE clan=?", c.id());
            run("DELETE FROM clans WHERE id=?", c.id());
        });
    }

    // ---- trades --------------------------------------------------------

    void openDelivery(Delivery d) {
        run("INSERT INTO deliveries(id, player, slots, take, give, at) VALUES(?, ?, ?, ?, ?, ?)", d.id(), d.player(),
                String.join(",", d.slots().stream().map(String::valueOf).toList()), d.take(), d.give(), System.currentTimeMillis());
    }

    List<Delivery> openDeliveries(UUID player) {
        return all(r -> new Delivery(r.getString("id"), player,
                        r.getString("slots").isEmpty() ? List.of() : List.of(r.getString("slots").split(",")).stream().map(Integer::valueOf).toList(),
                        r.getBytes("take"), r.getBytes("give")),
                "SELECT * FROM deliveries WHERE player=? AND done=0 ORDER BY at, id", player);
    }

    boolean deliveryExists(String id) {
        return one(r -> 1, "SELECT 1 FROM deliveries WHERE id=?", id) != null;
    }

    void closeDelivery(String id) {
        run("UPDATE deliveries SET done=1 WHERE id=?", id);
    }

    // ---- market --------------------------------------------------------

    enum Sort {
        NEWEST("l.id DESC"), CHEAPEST("l.price, l.id"), NAME("l.words, l.price");

        private final String sql;

        Sort(String sql) {
            this.sql = sql;
        }
    }

    private static Listing listing(ResultSet r) throws SQLException {
        return new Listing(r.getLong("id"), UUID.fromString(r.getString("seller")), r.getString("name"), r.getBytes("item"),
                r.getLong("price"), r.getLong("at"));
    }

    private static final String LISTING = "SELECT l.*, a.name FROM listings l JOIN accounts a ON a.id='player:'||l.seller WHERE l.state='open'";

    /** Open listings, one page at a time. seller and search may be null. */
    List<Listing> listings(UUID seller, String search, Sort sort, int limit, int offset) {
        return all(Bank::listing, LISTING + " AND (?1 IS NULL OR l.seller=?1) AND (?2 IS NULL OR instr(l.words, ?2)>0) ORDER BY "
                + sort.sql + " LIMIT ?3 OFFSET ?4", seller, search, limit, offset);
    }

    Listing listing(long id) {
        return one(Bank::listing, LISTING + " AND l.id=?", id);
    }

    int countListings(UUID seller, String search) {
        return one(r -> r.getInt(1), "SELECT COUNT(*) FROM listings WHERE state='open' AND (?1 IS NULL OR seller=?1) AND (?2 IS NULL OR instr(words, ?2)>0)",
                seller, search);
    }

    void addListing(UUID seller, byte[] item, String words, long price) {
        run("INSERT INTO listings(seller, item, words, price, at) VALUES(?, ?, ?, ?, ?)", seller, item, words, price, System.currentTimeMillis());
    }

    /** Closes a listing, once. Call it inside the change that hands the item over. */
    void closeListing(long id, UUID buyer) {
        if (run("UPDATE listings SET state=?, buyer=? WHERE id=? AND state='open'", buyer == null ? "back" : "sold", buyer, id) != 1) {
            throw new Refused("That is not for sale any more.");
        }
    }

    // ---- backup --------------------------------------------------------

    /** A complete copy for this day, once. The newest 14 are kept. */
    void backup(Path folder, String day) throws IOException {
        Files.createDirectories(folder);
        Path to = folder.resolve("bank-" + day + ".db");
        if (Files.exists(to)) {
            return;
        }
        Path tmp = folder.resolve("bank.tmp");
        Files.deleteIfExists(tmp);
        run("VACUUM INTO ?", tmp.toAbsolutePath().toString());
        Files.move(tmp, to);
        try (var files = Files.list(folder)) {
            List<Path> old = files.filter(p -> p.getFileName().toString().matches("bank-\\d{4}-\\d\\d-\\d\\d\\.db")).sorted().toList();
            for (int i = 0; i < old.size() - 14; i++) {
                Files.delete(old.get(i));
            }
        }
    }
}
