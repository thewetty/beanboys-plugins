package net.thewetty.beanbank;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

final class Commands implements TabExecutor {

    private static final List<String> ADMIN = List.of("give", "take", "log", "payout", "check", "reload", "clanleader", "clanend");

    private final BeanBankPlugin plugin;
    private final Trades trades;
    private final Market market;

    Commands(BeanBankPlugin plugin, Trades trades, Market market) {
        this.plugin = plugin;
        this.trades = trades;
        this.market = market;
    }

    private Bank bank() {
        return plugin.bank();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            if (command.getName().equals("bank")) {
                bankCommand(sender, args);
            } else if (command.getName().equals("vault")) {
                if (!sender.hasPermission("beanbank.admin")) {
                    throw new Refused("Only ops can look into the vault.");
                }
                plugin.diamonds().vault(sender, args);
            } else if (command.getName().equals("noble")) {
                plugin.nobles().noble(sender, args);
            } else if (!(sender instanceof Player p)) {
                sender.sendMessage("Only players can use this.");
            } else {
                switch (command.getName()) {
                    case "pay" -> pay(p, args);
                    case "clan" -> clan(p, args);
                    case "cc" -> clanChat(p, String.join(" ", args));
                    case "trade" -> trade(p, args);
                    case "market" -> market(p, args);
                    case "land" -> plugin.plots().command(p, args);
                    case "home" -> plugin.homes().command(p, args);
                    case "exchange" -> plugin.diamonds().exchange(p, args);
                    case "donate" -> plugin.nobles().donate(p, args);
                    case "war" -> plugin.wars().command(p, args);
                    default -> { }
                }
            }
        } catch (Refused e) {
            plugin.tell(sender, e.getMessage());
        } catch (BankException e) {
            plugin.report(e);
            plugin.tell(sender, "The bank has a problem right now. Nothing was changed.");
        }
        return true;
    }

    // ---- reading what people typed -------------------------------------

    static long amount(String s) {
        String digits = s.replace(",", "");
        if (!digits.matches("\\d{1,13}") || Long.parseLong(digits) < 1) {
            throw new Refused("\"" + s + "\" is not an amount. Use a whole number, such as 50.");
        }
        return Long.parseLong(digits);
    }

    private long amount(String s, String account) {
        if (!s.equalsIgnoreCase("all")) {
            return amount(s);
        }
        long all = bank().balance(account);
        if (all == 0) {
            throw new Refused("There is nothing to move.");
        }
        return all;
    }

    /** Anyone who has played here, online or not. */
    UUID someone(String name) {
        UUID id = null;
        if (name.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            id = UUID.fromString(name);
            if (bank().hasAccount(id)) {
                return id;
            }
        } else {
            UUID known = bank().find(name);
            if (known != null) {
                return known;
            }
        }
        // Played before BeanBank came, and has not joined since.
        OfflinePlayer old = id != null ? Bukkit.getOfflinePlayer(id) : Bukkit.getOfflinePlayerIfCached(name);
        if (old == null || old.getName() == null || !old.hasPlayedBefore()) {
            throw new Refused("Nobody called " + name + " has played here.");
        }
        bank().meet(old.getUniqueId(), old.getName(), Math.max(0, plugin.getConfig().getLong("starting-money")));
        return old.getUniqueId();
    }

    private static String rest(String[] args, int from) {
        return from >= args.length ? "" : String.join(" ", Arrays.copyOfRange(args, from, args.length)).trim();
    }

    private void tellIfHere(UUID player, String line) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            plugin.tell(p, line);
            plugin.ding(p, "minecraft:entity.experience_orb.pickup", 1f);
        }
    }

    // ---- /bank ---------------------------------------------------------

    private void bankCommand(CommandSender to, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && to.hasPermission("beanbank.admin")) {
            admin(to, sub, args);
            return;
        }
        switch (sub) {
            case "" -> {
                if (!(to instanceof Player p)) {
                    to.sendMessage("Use: bank top, or bank " + String.join("|", ADMIN));
                    return;
                }
                plugin.tell(p, "You have " + plugin.money(plugin.balance(p)) + ". It is safe in the bank, even when you die.");
                history(p, Bank.account(p.getUniqueId()), 6);
                Bank.Clan c = bank().clanOf(p.getUniqueId());
                if (c != null) {
                    plugin.tell(p, "The " + c.name() + " vault has " + plugin.money(bank().balance(c.account())) + ".");
                }
            }
            case "top" -> {
                plugin.tell(to, "Richest players:");
                int n = 1;
                for (Bank.Rich r : bank().richest(10)) {
                    to.sendMessage(Component.text("  " + n++ + ". " + r.name() + "  ", NamedTextColor.GRAY)
                            .append(Component.text(plugin.money(r.balance()), NamedTextColor.GOLD)));
                }
            }
            default -> plugin.tell(to, "/bank shows your money, /bank top the richest players. "
                    + "/pay <player> <amount> sends money. You earn by playing, defeating monsters, new advancements, quests and bosses.");
        }
    }

    private void history(CommandSender to, String account, int lines) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneId.of("America/New_York"));
        for (Bank.Entry e : bank().entries(account, lines).reversed()) {
            to.sendMessage(Component.text("  " + f.format(Instant.ofEpochMilli(e.at())) + "  ", NamedTextColor.DARK_GRAY)
                    .append(Component.text((e.delta() > 0 ? "+" : "") + BeanBankPlugin.number(e.delta()), e.delta() > 0 ? NamedTextColor.GREEN : NamedTextColor.RED))
                    .append(Component.text("  " + e.note(), NamedTextColor.GRAY)));
        }
    }

    private void admin(CommandSender to, String sub, String[] args) {
        switch (sub) {
            case "give", "take" -> {
                if (args.length < 3) {
                    throw new Refused("Use: bank " + sub + " <player> <amount> [reason]");
                }
                UUID who = someone(args[1]);
                long n = amount(args[2]);
                String why = rest(args, 3).isEmpty() ? (sub.equals("give") ? "From " : "Taken by ") + to.getName() : rest(args, 3);
                bank().adjust(Bank.account(who), sub.equals("give") ? n : -n, "ADMIN", why);
                plugin.tell(to, bank().name(who) + " now has " + plugin.money(bank().balance(Bank.account(who))) + ".");
                tellIfHere(who, plugin.signed(sub.equals("give") ? n : -n) + ". " + why + ".");
            }
            case "payout" -> {
                if (args.length < 5) {
                    throw new Refused("Use: bank payout <player or uuid> <amount> <unique id> <reason>");
                }
                UUID who = someone(args[1]);
                boolean paid = plugin.payout(args[3], who, amount(args[2]), rest(args, 4));
                plugin.tell(to, paid ? "Paid " + bank().name(who) + " " + plugin.money(amount(args[2])) + "." : "Not paid: "
                        + bank().name(who) + " already has the reward " + args[3] + ", or their account is full.");
            }
            case "log" -> {
                if (args.length < 2) {
                    throw new Refused("Use: bank log <player>, or bank log clan <name>");
                }
                Bank.Clan c = args[1].equalsIgnoreCase("clan") ? needClan(rest(args, 2)) : null;
                String account = c != null ? c.account() : Bank.account(someone(args[1]));
                plugin.tell(to, (c != null ? c.name() : args[1]) + " has " + plugin.money(bank().balance(account)) + ".");
                history(to, account, 30);
            }
            case "check" -> {
                List<String> wrong = bank().mistakes();
                plugin.tell(to, wrong.isEmpty() ? "Every balance matches its history." : "These balances do not match their history:");
                wrong.forEach(w -> plugin.tell(to, w));
            }
            case "reload" -> {
                plugin.reloadConfig();
                plugin.loadLand();
                plugin.nobles().load();
                plugin.nobles().refresh();
                plugin.tell(to, "Settings are loaded again.");
            }
            case "clanleader" -> {
                if (args.length < 2) {
                    throw new Refused("Use: bank clanleader <player>, to make them the leader of the clan they are in");
                }
                UUID who = someone(args[1]);
                Bank.Clan c = bank().clanOf(who);
                if (c == null) {
                    throw new Refused(bank().name(who) + " is not in a clan.");
                }
                bank().setLeader(c, who);
                plugin.tell(to, bank().name(who) + " now leads " + c.name() + ".");
                tellClan(c, bank().name(who) + " now leads the clan.");
            }
            case "clanend" -> {
                Bank.Clan c = needClan(rest(args, 1));
                end(c);
                plugin.tell(to, c.name() + " is gone. The money in the vault went to its members.");
            }
            default -> { }
        }
    }

    // ---- /pay ----------------------------------------------------------

    private void pay(Player p, String[] args) {
        if (args.length != 2) {
            throw new Refused("Use: /pay <player> <amount>");
        }
        UUID who = someone(args[0]);
        if (who.equals(p.getUniqueId())) {
            throw new Refused("You can't pay yourself.");
        }
        String mine = Bank.account(p.getUniqueId());
        long n = amount(args[1], mine);
        if (n > bank().balance(mine)) {
            throw new Refused("You only have " + plugin.money(bank().balance(mine)) + ".");
        }
        String name = bank().name(who);
        bank().move(mine, Bank.account(who), n, "PAY", "To " + name, "From " + p.getName());
        plugin.tell(p, "You sent " + name + " " + plugin.money(n) + ". You have " + plugin.money(plugin.balance(p)) + " left.");
        tellIfHere(who, p.getName() + " sent you " + plugin.money(n) + ".");
    }

    // ---- /trade --------------------------------------------------------

    private void trade(Player p, String[] args) {
        if (args.length != 1) {
            throw new Refused("Use: /trade <player>. You can swap items and " + plugin.manyName() + " in one safe window.");
        }
        Player other = Bukkit.getPlayerExact(args[0]);
        if (other == null && args[0].equalsIgnoreCase("claim")) {
            plugin.handover().recover(p, true);
            return;
        }
        if (other == null) {
            throw new Refused(args[0] + " is not online.");
        }
        trades.ask(p, other);
    }

    // ---- /market -------------------------------------------------------

    private void market(Player p, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> market.browse(p, null);
            case "mine" -> market.mine(p);
            case "search" -> {
                if (args.length < 2) {
                    throw new Refused("Use: /market search <word>");
                }
                market.browse(p, rest(args, 1).toLowerCase(Locale.ROOT));
            }
            case "sell" -> {
                if (args.length == 1) {
                    market.price(p, p.getInventory().getHeldItemSlot());
                } else if (args.length == 2) {
                    market.sell(p, p.getInventory().getHeldItemSlot(), p.getInventory().getItemInMainHand(), amount(args[1]));
                } else {
                    throw new Refused("Use: /market sell <price>, with the items in your hand. The price is for the whole stack.");
                }
            }
            case "claim" -> plugin.handover().recover(p, true);
            case "remove" -> {
                if (!p.hasPermission("beanbank.admin") || args.length != 2) {
                    throw new Refused("Use /market mine to take back something you are selling.");
                }
                market.remove(p, amount(args[1]));
            }
            default -> plugin.tell(p, "/market opens the shop. /market sell <price> sells what you hold, /market mine shows what you are selling, "
                    + "and /market search <word> finds things.");
        }
    }

    // ---- /clan ---------------------------------------------------------

    private Bank.Clan needClan(String name) {
        Bank.Clan c = bank().clan(name);
        if (c == null) {
            throw new Refused(name.isEmpty() ? "Which clan?" : "There is no clan called " + name + ".");
        }
        return c;
    }

    private Bank.Clan myClan(Player p) {
        Bank.Clan c = bank().clanOf(p.getUniqueId());
        if (c == null) {
            throw new Refused("You are not in a clan. Start one with /clan create <name>.");
        }
        return c;
    }

    private Bank.Clan myClanAsLeader(Player p) {
        Bank.Clan c = myClan(p);
        if (!c.leader().equals(p.getUniqueId())) {
            throw new Refused("Only the leader, " + bank().name(c.leader()) + ", can do that.");
        }
        return c;
    }

    private UUID memberOf(Bank.Clan c, String[] args, String usage) {
        if (args.length != 2) {
            throw new Refused("Use: " + usage);
        }
        return bank().members(c).stream().filter(m -> m.name().equalsIgnoreCase(args[1])).map(Bank.Member::id).findFirst()
                .orElseThrow(() -> new Refused(args[1] + " is not in " + c.name() + "."));
    }

    private void tellClan(Bank.Clan c, String line) {
        for (Bank.Member m : bank().members(c)) {
            Player p = Bukkit.getPlayer(m.id());
            if (p != null) {
                plugin.tell(p, "[" + c.name() + "] " + line);
            }
        }
    }

    private void end(Bank.Clan c) {
        List<Bank.Member> members = bank().members(c);
        long money = bank().balance(c.account());
        bank().disband(c);
        for (Bank.Member m : members) {
            plugin.refreshClan(m.id());
            tellIfHere(m.id(), "The clan " + c.name() + " has ended." + (money > 0 ? " You got your share of the vault." : ""));
        }
    }

    private void clan(Player p, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        UUID me = p.getUniqueId();
        switch (sub) {
            case "" -> {
                Bank.Clan c = bank().clanOf(me);
                if (c != null) {
                    show(p, c);
                    return;
                }
                plugin.tell(p, "A clan is a team with a shared vault of " + plugin.manyName() + ". Start one with /clan create <name>.");
                bank().invites(me).forEach(i -> plugin.tell(p, i.name() + " invited you. Type /clan join " + i.name() + "."));
                List<Bank.Clan> all = bank().clans();
                if (!all.isEmpty()) {
                    plugin.tell(p, "Clans: " + String.join(", ", all.stream().map(Bank.Clan::name).toList()) + ".");
                }
            }
            case "list" -> {
                List<Bank.Clan> all = bank().clans();
                plugin.tell(p, all.isEmpty() ? "There are no clans yet. Start one with /clan create <name>." : "Clans:");
                for (Bank.Clan c : all) {
                    plugin.tell(p, c.name() + ": " + String.join(", ", bank().members(c).stream().map(Bank.Member::name).toList()));
                }
            }
            case "create" -> {
                String name = rest(args, 1).replaceAll("\\s+", " ");
                if (!name.matches("[A-Za-z0-9][A-Za-z0-9 ]{1,18}[A-Za-z0-9]")) {
                    throw new Refused("A clan name has 3 to 20 letters, numbers and spaces.");
                }
                long price = Math.max(0, plugin.getConfig().getLong("clans.price"));
                if (price > plugin.balance(p)) {
                    throw new Refused("Starting a clan costs " + plugin.money(price) + ". You have " + plugin.money(plugin.balance(p)) + ".");
                }
                bank().createClan(me, name, price);
                plugin.refreshClan(me);
                plugin.tell(p, "You started the clan " + name + "! Invite people with /clan invite <player>.");
            }
            case "invite" -> {
                Bank.Clan c = myClan(p);
                if (args.length != 2) {
                    throw new Refused("Use: /clan invite <player>");
                }
                UUID who = someone(args[1]);
                Bank.Clan theirs = bank().clanOf(who);
                if (theirs != null) {
                    throw new Refused(bank().name(who) + " is already in " + (theirs.id() == c.id() ? "your clan." : "the clan " + theirs.name() + "."));
                }
                bank().invite(c, who);
                plugin.tell(p, "You invited " + bank().name(who) + "." + (Bukkit.getPlayer(who) == null ? " They will see it when they join." : ""));
                tellIfHere(who, p.getName() + " invited you to the clan " + c.name() + ". Type /clan join " + c.name() + " to join.");
            }
            case "join" -> {
                List<Bank.Clan> invites = bank().invites(me);
                Bank.Clan c = args.length == 1 && invites.size() == 1 ? invites.getFirst() : needClan(rest(args, 1));
                bank().join(c, me);
                plugin.refreshClan(me);
                tellClan(c, p.getName() + " joined the clan!");
            }
            case "leave" -> {
                Bank.Clan c = myClan(p);
                if (c.leader().equals(me)) {
                    throw new Refused(bank().members(c).size() == 1 ? "You are the only member. End the clan with /clan disband."
                            : "You are the leader. Hand over with /clan leader <player> first, or end the clan with /clan disband.");
                }
                bank().removeMember(c, me);
                plugin.refreshClan(me);
                plugin.tell(p, "You left " + c.name() + ".");
                tellClan(c, p.getName() + " left the clan.");
            }
            case "kick" -> {
                Bank.Clan c = myClanAsLeader(p);
                UUID who = memberOf(c, args, "/clan kick <player>");
                if (who.equals(me)) {
                    throw new Refused("You can't remove yourself. Use /clan leader or /clan disband.");
                }
                bank().removeMember(c, who);
                plugin.refreshClan(who);
                tellIfHere(who, "You were removed from " + c.name() + ".");
                tellClan(c, bank().name(who) + " was removed from the clan.");
            }
            case "leader" -> {
                Bank.Clan c = myClanAsLeader(p);
                UUID who = memberOf(c, args, "/clan leader <player>");
                bank().setLeader(c, who);
                tellClan(c, bank().name(who) + " now leads the clan.");
            }
            case "deposit" -> {
                Bank.Clan c = myClan(p);
                long n = clanAmount(args, "/clan deposit <amount>", Bank.account(me));
                if (n > plugin.balance(p)) {
                    throw new Refused("You only have " + plugin.money(plugin.balance(p)) + ".");
                }
                bank().move(Bank.account(me), c.account(), n, "VAULT", "Into the " + c.name() + " vault", p.getName());
                tellClan(c, p.getName() + " put " + plugin.money(n) + " in the vault. It has " + plugin.money(bank().balance(c.account())) + " now.");
            }
            case "withdraw" -> {
                Bank.Clan c = myClan(p);
                if (c.leaderOnly() && !c.leader().equals(me)) {
                    throw new Refused("In this clan only the leader, " + bank().name(c.leader()) + ", takes money out.");
                }
                long n = clanAmount(args, "/clan withdraw <amount>", c.account());
                if (n > bank().balance(c.account())) {
                    throw new Refused("The vault only has " + plugin.money(bank().balance(c.account())) + ".");
                }
                bank().move(c.account(), Bank.account(me), n, "VAULT", p.getName(), "From the " + c.name() + " vault");
                tellClan(c, p.getName() + " took " + plugin.money(n) + " from the vault. It has " + plugin.money(bank().balance(c.account())) + " now.");
            }
            case "vault" -> {
                Bank.Clan c = myClan(p);
                if (args.length == 1) {
                    plugin.tell(p, "The " + c.name() + " vault has " + plugin.money(bank().balance(c.account())) + ".");
                    history(p, c.account(), 10);
                    return;
                }
                myClanAsLeader(p);
                boolean only = switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "leader" -> true;
                    case "everyone" -> false;
                    default -> throw new Refused("Use /clan vault everyone or /clan vault leader, to choose who can take money out.");
                };
                bank().setLeaderOnly(c, only);
                tellClan(c, only ? "Only the leader can take money out of the vault now." : "Everyone in the clan can take money out of the vault now.");
            }
            case "chat" -> clanChat(p, rest(args, 1));
            case "disband" -> {
                Bank.Clan c = myClanAsLeader(p);
                if (args.length != 2 || !args[1].equalsIgnoreCase("confirm")) {
                    throw new Refused("This ends " + c.name() + " for good and splits the vault evenly. To do it, type /clan disband confirm.");
                }
                end(c);
            }
            default -> plugin.tell(p, "/clan  create, invite, join, leave, deposit, withdraw, vault, chat, list. Leaders also: kick, leader, vault leader, vault everyone, disband.");
        }
    }

    private long clanAmount(String[] args, String usage, String account) {
        if (args.length != 2) {
            throw new Refused("Use: " + usage);
        }
        return amount(args[1], account);
    }

    private void show(Player p, Bank.Clan c) {
        plugin.tell(p, c.name() + ", led by " + bank().name(c.leader()));
        plugin.tell(p, "Members: " + String.join(", ", bank().members(c).stream().map(Bank.Member::name).toList()));
        plugin.tell(p, "Vault: " + plugin.money(bank().balance(c.account())) + ". " + (c.leaderOnly() ? "Only the leader" : "Everyone") + " can take money out.");
        if (plugin.nobles().isOn()) {
            plugin.tell(p, plugin.nobles().clanLine(c));
        }
        plugin.tell(p, "/clan deposit and /clan withdraw move money, /clan vault shows who did, and /cc talks to the clan.");
    }

    private void clanChat(Player p, String message) {
        Bank.Clan c = myClan(p);
        if (message.isBlank()) {
            throw new Refused("Use: /cc <message>");
        }
        Component line = Component.text("[" + c.name() + "] ", NamedTextColor.AQUA)
                .append(Component.text(p.getName() + ": ", NamedTextColor.WHITE)).append(Component.text(message, NamedTextColor.AQUA));
        for (Bank.Member m : bank().members(c)) {
            Player to = Bukkit.getPlayer(m.id());
            if (to != null) {
                to.sendMessage(line);
            }
        }
        plugin.getLogger().info("[" + c.name() + "] " + p.getName() + ": " + message);
    }

    // ---- tab -----------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        switch (command.getName()) {
            case "bank" -> {
                if (args.length == 1) {
                    out.add("top");
                    out.add("help");
                    if (sender.hasPermission("beanbank.admin")) {
                        out.addAll(ADMIN);
                    }
                } else if (args.length == 2) {
                    addOnline(sender, out);
                }
            }
            case "pay", "trade" -> {
                if (args.length == 1) {
                    addOnline(sender, out);
                }
            }
            case "market" -> {
                if (args.length == 1) {
                    out.addAll(List.of("sell", "mine", "search"));
                }
            }
            case "clan" -> {
                if (args.length == 1) {
                    out.addAll(List.of("create", "invite", "join", "leave", "deposit", "withdraw", "vault", "chat", "list", "kick", "leader", "disband"));
                } else if (args.length == 2 && List.of("invite", "kick", "leader").contains(args[0].toLowerCase(Locale.ROOT))) {
                    addOnline(sender, out);
                } else if (args.length == 2 && args[0].equalsIgnoreCase("vault")) {
                    out.addAll(List.of("everyone", "leader"));
                }
            }
            case "noble" -> {
                if (args.length == 1) {
                    out.addAll(List.of("ranks", "top", "clans", "title", "sparkle"));
                    if (sender.hasPermission("beanbank.admin")) {
                        out.add("undo");
                    }
                } else if (args.length == 2) {
                    switch (args[0].toLowerCase(Locale.ROOT)) {
                        case "title" -> out.addAll(List.of("king", "queen"));
                        case "sparkle" -> out.addAll(List.of("on", "off"));
                        case "undo" -> addOnline(sender, out);
                        default -> { }
                    }
                }
            }
            case "land" -> landWords(sender, args, out);
            case "home" -> {
                if (args.length == 1) {
                    out.addAll(List.of("set", "info"));
                }
            }
            case "exchange" -> {
                if (args.length == 1) {
                    out.add("all");
                }
            }
            case "vault" -> {
                if (args.length == 1 && sender.hasPermission("beanbank.admin")) {
                    out.addAll(List.of("info", "log", "take"));
                }
            }
            case "war" -> {
                if (args.length == 1) {
                    out.addAll(List.of("challenge", "accept", "decline", "join"));
                    if (sender.hasPermission("beanbank.admin")) {
                        out.add("stop");
                    }
                }
            }
            default -> { }
        }
        return out.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(last)).toList();
    }

    private void landWords(CommandSender sender, String[] args, List<String> out) {
        if (args.length == 1) {
            out.addAll(List.of("size", "spend", "corner", "buy", "show", "list", "expand", "trust", "untrust", "clan", "giveup", "help"));
            if (sender.hasPermission("beanbank.admin")) {
                out.addAll(List.of("all", "server", "allow", "remove", "bypass"));
            }
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "trust", "allow" -> addOnline(sender, out);
                case "untrust" -> {
                    if (sender instanceof Player p) {
                        out.addAll(plugin.plots().trustedHere(p));
                    }
                }
                case "clan" -> out.addAll(List.of("on", "off"));
                case "size" -> out.addAll(List.of("16", "24", "32", "48"));
                default -> { }
            }
        }
    }

    private static void addOnline(CommandSender sender, List<String> out) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.equals(sender)) {
                out.add(p.getName());
            }
        }
    }
}
