package net.thewetty.beanmenu;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BeanMenuPlugin extends JavaPlugin implements Listener {

    static final Section.Icon NOW = new Section.Icon("clock_00", "clock_item");
    private static final Section.Icon BOOK = new Section.Icon("knowledge_book", "book_enchanted");
    private static final Section.Icon TOOLS = new Section.Icon("comparator", "comparator");
    private static final Section.Icon BACK = new Section.Icon("arrow", "arrow");
    static final Page.Button GUIDE = new Page.Button("Guidebook", BOOK, "How everything here works", () -> { });
    /** {player}, {anyone}, {member}, {invite}, {pick} or {pick!not,these}, {number:Label}, {text:Label:longest}. */
    private static final Pattern BLANK = Pattern.compile("\\{(\\w+)(?:!([^}:]*))?(?::([^}:]*))?(?::(\\d+))?}");
    /** The Java version that has a texture sheet for items: 1.21.11. Older games would show the picture's name instead. */
    private static final int PICTURES = 774;
    /** The first Java version that has the menu key: 1.21.6. */
    private static final int MENU_KEY = 771;

    private record Open(int number, Page page) {
    }

    private final Map<UUID, Open> open = new HashMap<>();
    private List<Section> sections = List.of();
    private int counter;
    private boolean geyser;
    private boolean via;
    private NamespacedKey bookKey;
    private NamespacedKey readKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        newSettings();
        bookKey = new NamespacedKey(this, "book");
        readKey = new NamespacedKey(this, "guide-read");
        geyser = Bukkit.getPluginManager().getPlugin("Geyser-Spigot") != null;
        via = Bukkit.getPluginManager().getPlugin("ViaVersion") != null;
        read();
        getServer().getPluginManager().registerEvents(this, this);
        registerCommand("menu", "Everything you can do here, in one menu", List.of("guide"), new MenuCommand());
    }

    /** 1.0.0 counted reminders. Its setting makes way for the new one, and everything else in the file stays. */
    private void newSettings() {
        if (getConfig().contains("join-tips", true)) {
            boolean off = getConfig().getInt("join-tips") == 0;
            getConfig().set("join-tips", null);
            getConfig().set("guide-reminder", off ? 0 : getConfig().getInt("guide-reminder"));
            getConfig().setComments("guide-reminder", List.of("Players who have never opened the guidebook are told about it when they join, and again every so many minutes.",
                    "It stops for good once they open it. 0 turns it off."));
            saveConfig();
        }
    }

    private void read() {
        sections = Sections.load(getDataFolder().toPath().toAbsolutePath().getParent(), getLogger()::warning);
    }

    // ---- what is there ---------------------------------------------------

    private List<Section> sections() {
        List<String> hide = getConfig().getStringList("hide");
        return sections.stream().filter(s -> !hide.contains(s.id()) && isOn(s.plugin())
                && (s.command().isEmpty() || Bukkit.getPluginCommand(s.command()) != null)).toList();
    }

    private static boolean isOn(String plugin) {
        return plugin.isEmpty() || Bukkit.getPluginManager().isPluginEnabled(plugin);
    }

    private boolean fits(Player p, Section.Entry e) {
        String command = (e.show() != null ? e.show() : e.run()).split(" ")[0];
        return (e.permission().isEmpty() || p.hasPermission(e.permission())) && has(e.needs())
                && Bukkit.getCommandMap().getCommand(command) != null && Facts.holds(p, e.when());
    }

    /** True for "" and for "BossNights" or "BossNights 1.1.0" when that plugin is on and at least that new. */
    private static boolean has(String needs) {
        if (needs.isEmpty()) {
            return true;
        }
        String[] w = needs.split(" ");
        Plugin p = Bukkit.getPluginManager().getPlugin(w[0]);
        if (p == null || !p.isEnabled()) {
            return false;
        }
        if (w.length == 1) {
            return true;
        }
        String[] have = p.getPluginMeta().getVersion().split("\\D+");
        String[] want = w[1].split("\\D+");
        for (int i = 0; i < want.length; i++) {
            int a = i < have.length && !have[i].isEmpty() ? Integer.parseInt(have[i]) : 0;
            int b = Integer.parseInt(want[i]);
            if (a != b) {
                return a > b;
            }
        }
        return true;
    }

    // ---- pages -----------------------------------------------------------

    private static Component title(String text) {
        return Component.text(text, NamedTextColor.GOLD, TextDecoration.BOLD);
    }

    private static Component line(String text) {
        return Component.text(text, NamedTextColor.WHITE);
    }

    private Page.Button back(Player p, String label, Runnable to) {
        return new Page.Button(label, BACK, "", to);
    }

    private Page.Button closing(Player p) {
        return new Page.Button("Close", null, "", p::closeDialog);
    }

    private Runnable home(Player p) {
        return () -> show(p, homePage(p));
    }

    private Page homePage(Player p) {
        List<Component> body = new ArrayList<>(Facts.now(p));
        getConfig().getStringList("news").forEach(n -> body.add(Component.text(n, NamedTextColor.YELLOW)));
        List<Page.Button> buttons = new ArrayList<>();
        for (Section s : sections()) {
            buttons.add(new Page.Button(s.name(), s.icon(), s.tip(), () -> show(p, sectionPage(p, s))));
        }
        buttons.add(new Page.Button(GUIDE.label(), GUIDE.icon(), GUIDE.tip(), () -> show(p, guidePage(p))));
        if (sections().stream().anyMatch(s -> hasTools(p, s))) {
            buttons.add(new Page.Button("Server tools", TOOLS, "Only ops see this", () -> show(p, toolsPage(p))));
        }
        return new Page(title(getConfig().getString("title", "Menu")), null, body, null, buttons, closing(p), JavaView.columns(buttons.size()));
    }

    private Page sectionPage(Player p, Section s) {
        List<Component> body = new ArrayList<>();
        s.about().forEach(a -> body.add(Component.text(a, NamedTextColor.GRAY)));
        if (s.live() != null) {
            List<Component> live = s.live().equals("@boss") ? Facts.boss() : answer(p, s.live());
            if (live != null && !live.isEmpty()) {
                if (!body.isEmpty()) {
                    body.add(Component.empty());
                }
                body.addAll(live);
            }
        }
        Runnable here = () -> show(p, sectionPage(p, s));
        List<Page.Button> buttons = entries(p, s.buttons(), here);
        if (!s.guide().isEmpty()) {
            buttons.add(new Page.Button("How it works", BOOK, "", () -> {
                readGuide(p);
                show(p, text(s, s.guide(), back(p, "Back", here)));
            }));
        }
        return new Page(title(s.name()), s.icon(), body, null, buttons, back(p, "Back to menu", home(p)), buttons.size() < 3 ? 1 : JavaView.columns(buttons.size()));
    }

    private static Page text(Section s, List<String> lines, Page.Button exit) {
        return new Page(title(s.name()), s.icon(), lines.stream().map(BeanMenuPlugin::line).toList(), null, List.of(), exit, 1);
    }

    /** The guidebook's contents. Its pages are the parts' own guides, with a next button to read on. */
    private Page guidePage(Player p) {
        readGuide(p);
        List<Section> pages = sections().stream().filter(s -> !s.guide().isEmpty()).toList();
        List<Page.Button> buttons = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            int at = i;
            buttons.add(new Page.Button(pages.get(i).name(), pages.get(i).icon(), "", () -> show(p, guidePage(p, pages, at))));
        }
        return new Page(title(GUIDE.label()), BOOK, List.of(Component.text("Pick a page, or start at the first and read on.", NamedTextColor.GRAY)),
                null, buttons, back(p, "Back to menu", home(p)), JavaView.columns(buttons.size()));
    }

    private Page guidePage(Player p, List<Section> pages, int at) {
        Page page = text(pages.get(at), pages.get(at).guide(), back(p, "Contents", () -> show(p, guidePage(p))));
        List<Page.Button> turn = new ArrayList<>();
        if (at > 0) {
            turn.add(new Page.Button("Previous", null, pages.get(at - 1).name(), () -> show(p, guidePage(p, pages, at - 1))));
        }
        if (at < pages.size() - 1) {
            turn.add(new Page.Button("Next", null, pages.get(at + 1).name(), () -> show(p, guidePage(p, pages, at + 1))));
        }
        return new Page(page.title(), page.icon(), page.body(), null, turn, page.exit(), Math.max(1, turn.size()));
    }

    private boolean hasTools(Player p, Section s) {
        return p.hasPermission(s.toolsPermission()) && s.tools().stream().anyMatch(e -> fits(p, e));
    }

    private Page toolsPage(Player p) {
        List<Page.Button> buttons = new ArrayList<>();
        for (Section s : sections()) {
            if (hasTools(p, s)) {
                buttons.add(new Page.Button(s.name(), s.icon(), "", () -> show(p, toolsPage(p, s))));
            }
        }
        return new Page(title("Server tools"), TOOLS, List.of(Component.text("Only ops see this page.", NamedTextColor.GRAY)),
                null, buttons, back(p, "Back to menu", home(p)), JavaView.columns(buttons.size()));
    }

    private Page toolsPage(Player p, Section s) {
        List<Page.Button> buttons = entries(p, s.tools(), () -> show(p, toolsPage(p, s)));
        return new Page(title(s.name() + " tools"), s.icon(), List.of(), null, buttons, back(p, "Back", () -> show(p, toolsPage(p))),
                buttons.size() < 3 ? 1 : JavaView.columns(buttons.size()));
    }

    private List<Page.Button> entries(Player p, List<Section.Entry> entries, Runnable from) {
        List<Page.Button> out = new ArrayList<>();
        for (Section.Entry e : entries) {
            if (fits(p, e)) {
                out.add(new Page.Button(e.label(), e.icon(), e.tip(), () -> fill(p, e, e.show() != null ? e.show() : e.run(), from)));
            }
        }
        return out;
    }

    // ---- doing things ----------------------------------------------------

    /** Asks for whatever the command still needs, one screen at a time, then runs it. */
    private void fill(Player p, Section.Entry e, String command, Runnable from) {
        Matcher m = BLANK.matcher(command);
        if (!m.find()) {
            if (e.confirm() == null) {
                finish(p, e, command, from);
                return;
            }
            Page.Button yes = new Page.Button("Yes, " + e.label().substring(0, 1).toLowerCase(Locale.ROOT) + e.label().substring(1),
                    e.icon(), "", () -> finish(p, e, command, from));
            show(p, new Page(title(e.label()), e.icon(), List.of(line(e.confirm())), null, List.of(yes), back(p, "No, go back", from), 1));
            return;
        }
        // What was picked may hold any sign, also a brace, so later blanks are looked for only after it.
        Consumer<String> next = v -> fill(p, e, command.substring(0, m.start()) + v.replace('{', '(').replace('}', ')') + command.substring(m.end()), from);
        Page.Button exit = back(p, "Back", from);
        String kind = m.group(1);
        String asks = m.group(3) == null ? "" : m.group(3);
        switch (kind) {
            case "number", "text" -> {
                boolean number = kind.equals("number");
                int longest = m.group(4) != null ? Integer.parseInt(m.group(4)) : number ? 13 : 100;
                show(p, typing(p, e, asks, longest, exit, typed -> {
                    String v = typed.replace(",", "");
                    if (number && !v.matches("\\d+") && !v.equalsIgnoreCase("all")) {
                        show(p, new Page(title(e.label()), e.icon(), List.of(line("Type a whole number, such as 50.")), null,
                                List.of(new Page.Button("Try again", null, "", () -> fill(p, e, command, from))), exit, 1));
                    } else {
                        next.accept(number ? v : typed);
                    }
                }));
            }
            case "player", "anyone" -> {
                List<Page.Button> buttons = new ArrayList<>();
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (o != p && p.canSee(o)) {
                        buttons.add(new Page.Button(o.getName(), null, o.getPlayerProfile(), "", x -> next.accept(o.getName())));
                    }
                }
                boolean none = buttons.isEmpty();
                if (kind.equals("anyone")) {
                    buttons.add(new Page.Button("Someone else...", new Section.Icon("name_tag", "name_tag"), "Type a name. They can be offline.",
                            () -> show(p, typing(p, e, "Player's name", 20, exit, next))));
                }
                show(p, new Page(title(e.label()), e.icon(), List.of(line(none ? "Nobody else is online right now." : "Who?")), null, buttons, exit, JavaView.columns(buttons.size())));
            }
            default -> {
                List<String> not = m.group(2) == null ? List.of() : List.of(m.group(2).split(","));
                List<String> all = switch (kind) {
                    case "member" -> Facts.clanmates(p);
                    case "invite" -> Facts.invites(p);
                    default -> Answers.options(p, command.substring(0, m.start()));
                };
                List<Page.Button> buttons = new ArrayList<>();
                for (String o : all) {
                    if (!not.contains(o)) {
                        Player who = Bukkit.getPlayerExact(o);
                        buttons.add(new Page.Button(who != null ? o : nice(o), null, who == null ? null : who.getPlayerProfile(), "", x -> next.accept(o)));
                    }
                }
                show(p, new Page(title(e.label()), e.icon(), List.of(line(buttons.isEmpty() ? "There is nothing to pick right now."
                        : asks.isEmpty() ? "Which one?" : asks)), null, buttons, exit, JavaView.columns(buttons.size())));
            }
        }
    }

    private static String nice(String option) {
        return option.substring(0, 1).toUpperCase(Locale.ROOT) + option.substring(1);
    }

    private Page typing(Player p, Section.Entry e, String asks, int longest, Page.Button exit, Consumer<String> then) {
        return new Page(title(e.label()), e.icon(), List.of(), new Page.Input(asks, longest), List.of(new Page.Button("OK", null, null, "", typed -> {
            String clean = typed == null ? "" : typed.replaceAll("[\\p{Cntrl}§]", "").trim();
            if (clean.isEmpty()) {
                show(p, typing(p, e, asks, longest, exit, then));
            } else {
                then.accept(clean.length() > longest ? clean.substring(0, longest) : clean);
            }
        })), exit, 1);
    }

    private void finish(Player p, Section.Entry e, String command, Runnable from) {
        List<Component> said = e.show() == null ? null : answer(p, command);
        if (said != null && !said.isEmpty()) {
            show(p, new Page(title(e.label()), e.icon(), said, null, List.of(), back(p, "Back", from), 1));
            return;
        }
        p.closeDialog();
        if (said == null) {
            // A tick later, so that a window the command opens comes after this one is gone.
            getServer().getScheduler().runTask(this, () -> {
                if (p.isOnline()) {
                    p.performCommand(command);
                }
            });
        }
    }

    /** Null when the command has to be typed for the player instead. */
    private List<Component> answer(Player p, String command) {
        try {
            return Answers.ask(p, command);
        } catch (RuntimeException | LinkageError ex) {
            // Not tried again as a normal command, because part of it may have happened.
            getLogger().log(Level.WARNING, "/" + command + " went wrong from the menu", ex);
            return List.of(Component.text("That didn't work. Try typing /" + command + ".", NamedTextColor.RED));
        }
    }

    // ---- showing and answering -------------------------------------------

    private void show(Player p, Page page) {
        int number = ++counter;
        open.put(p.getUniqueId(), new Open(number, page));
        if (geyser && BedrockView.isBedrock(p.getUniqueId())) {
            BedrockView.show(p.getUniqueId(), page, (button, typed) -> getServer().getScheduler().runTask(this, () -> press(p, number, button, typed)));
        } else {
            p.showDialog(JavaView.dialog(page, number, !via || version(p) >= PICTURES));
        }
    }

    private static int version(Player p) {
        try {
            Object api = Class.forName("com.viaversion.viaversion.api.Via", true, Bukkit.getPluginManager().getPlugin("ViaVersion").getClass().getClassLoader())
                    .getMethod("getAPI").invoke(null);
            return (int) api.getClass().getMethod("getPlayerVersion", UUID.class).invoke(api, p.getUniqueId());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Integer.MAX_VALUE;
        }
    }

    /** Each page can be answered once, so a double click never pays twice. */
    private void press(Player p, int number, int button, String typed) {
        if (!p.isOnline()) {
            return;
        }
        Open o = open.get(p.getUniqueId());
        if (o == null || o.number() != number) {
            // An old page, from before a restart. The game waits for an answer, so give it one.
            show(p, homePage(p));
            return;
        }
        open.remove(p.getUniqueId());
        if (button >= 0 && button < o.page().buttons().size()) {
            o.page().buttons().get(button).action().accept(typed);
        } else {
            o.page().exit().action().accept(null);
        }
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent e) {
        if (!e.getIdentifier().namespace().equals(JavaView.SPACE) || !(e.getCommonConnection() instanceof PlayerGameConnection c)) {
            return;
        }
        Player p = c.getPlayer();
        String[] at = e.getIdentifier().value().split("/");
        if (at.length == 2 && at[0].equals("s")) {
            go(p, at[1]);
        } else if (at.length == 3 && at[0].equals("b") && at[1].matches("\\d{1,9}") && at[2].matches("\\d{1,4}")) {
            var typed = e.getDialogResponseView();
            press(p, Integer.parseInt(at[1]), Integer.parseInt(at[2]), typed == null ? null : typed.getText("typed"));
        }
    }

    private void go(Player p, String where) {
        switch (where) {
            case "guide" -> show(p, guidePage(p));
            case "tools" -> show(p, sections().stream().anyMatch(s -> hasTools(p, s)) ? toolsPage(p) : homePage(p));
            default -> show(p, sections().stream().filter(s -> s.id().equals(where)).findFirst().map(s -> sectionPage(p, s)).orElseGet(() -> homePage(p)));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        open.remove(e.getPlayer().getUniqueId());
    }

    // ---- the book, the tip and the command -------------------------------

    private boolean isBook(ItemStack i) {
        return i != null && i.getType() == Material.KNOWLEDGE_BOOK && i.getPersistentDataContainer().has(bookKey, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction().isRightClick() && isBook(e.getItem())) {
            e.setCancelled(true);
            show(e.getPlayer(), homePage(e.getPlayer()));
        }
    }

    private void giveBook(Player p) {
        for (ItemStack i : p.getInventory().getContents()) {
            if (isBook(i)) {
                p.sendMessage(Component.text("You already have the menu book. Hold it and use it.", NamedTextColor.GRAY));
                return;
            }
        }
        ItemStack book = ItemStack.of(Material.KNOWLEDGE_BOOK);
        book.editMeta(m -> {
            m.itemName(Component.text(getConfig().getString("title", "Server") + " menu", NamedTextColor.GOLD));
            m.lore(List.of(Component.text("Use it to open the menu", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            m.getPersistentDataContainer().set(bookKey, PersistentDataType.BYTE, (byte) 1);
        });
        p.sendMessage(Component.text(p.getInventory().addItem(book).isEmpty() ? "Hold the book and use it to open the menu."
                : "Your inventory is full. Make room, then type /menu book.", NamedTextColor.GRAY));
    }

    private boolean hasReadGuide(Player p) {
        return p.getPersistentDataContainer().has(readKey, PersistentDataType.BYTE);
    }

    private void readGuide(Player p) {
        p.getPersistentDataContainer().set(readKey, PersistentDataType.BYTE, (byte) 1);
    }

    /** Points a player to the guidebook until they have opened it once. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        int minutes = getConfig().getInt("guide-reminder", 10);
        if (minutes <= 0 || hasReadGuide(p)) {
            return;
        }
        getServer().getScheduler().runTaskTimer(this, task -> {
            // isConnected and not isOnline: that one is also true for the old Player after a rejoin.
            if (!p.isConnected() || hasReadGuide(p) || getConfig().getInt("guide-reminder", 10) <= 0) {
                task.cancel();
                return;
            }
            p.sendMessage(reminder(p));
        }, 60L, minutes * 1200L);
    }

    private Component reminder(Player p) {
        if (geyser && BedrockView.isBedrock(p.getUniqueId())) {
            return Component.text("Type /menu guide to learn how this server works. /menu book gives you a book that opens the menu.", NamedTextColor.GOLD);
        }
        boolean key = !via || version(p) >= MENU_KEY;
        return Component.text(key ? "Press G and pick Guidebook to learn how this server works. " : "Type /menu guide to learn how this server works. ", NamedTextColor.GOLD)
                .append(Component.text("[Open it now]", NamedTextColor.YELLOW, TextDecoration.UNDERLINED))
                .clickEvent(ClickEvent.runCommand("/menu guide"));
    }

    private final class MenuCommand implements BasicCommand {

        @Override
        public void execute(CommandSourceStack source, String[] args) {
            CommandSender to = source.getSender();
            String what = args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT);
            boolean admin = to.hasPermission("beanmenu.admin");
            if (what.equals("reload") && admin) {
                reloadConfig();
                read();
                to.sendMessage("The menu is loaded again. The G key gets a new title or new parts at the next restart.");
            } else if (what.equals("for") && admin) {
                Player p = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
                if (p == null) {
                    to.sendMessage("Use: menu for <player> [part]. The player must be online.");
                } else {
                    go(p, args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "home");
                }
            } else if (!(to instanceof Player p)) {
                to.sendMessage("From the console: menu reload, or menu for <player> [part]");
            } else if (what.equals("book")) {
                giveBook(p);
            } else {
                // Bedrock drops a screen that arrives while its chat is still closing.
                boolean bedrock = geyser && BedrockView.isBedrock(p.getUniqueId());
                getServer().getScheduler().runTaskLater(BeanMenuPlugin.this, () -> {
                    if (p.isOnline()) {
                        go(p, what);
                    }
                }, bedrock ? 15L : 1L);
            }
        }

        @Override
        public Collection<String> suggest(CommandSourceStack source, String[] args) {
            if (args.length > 1) {
                return List.of();
            }
            List<String> all = new ArrayList<>(sections().stream().map(Section::id).toList());
            all.addAll(List.of("guide", "book"));
            if (source.getSender().hasPermission("beanmenu.admin")) {
                all.addAll(List.of("tools", "reload", "for"));
            }
            String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return all.stream().filter(s -> s.startsWith(typed)).toList();
        }
    }
}
