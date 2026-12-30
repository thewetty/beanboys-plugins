package net.thewetty.beanbank;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * Swapping items and money between two players.
 *
 * <p>While the window is open nothing moves: the offers are pictures of items that are still in the players' own
 * inventories. A disconnect, a crash or a death at that point has nothing to undo.
 *
 * <p>When both have accepted, it all happens in one tick: (1) both players' files are saved as they are; (2) one
 * database transaction moves the money and writes down what each player gives and gets; (3) each inventory is changed
 * and saved together with a mark that says this trade is in it. If the server dies after (2), a player whose file has
 * no mark gets the change on joining, and a player whose file has it does not get it twice.
 */
final class Trades implements Listener {

    private static final int SIZE = 54;
    private static final int COLUMNS = 4;
    private static final int MAX_STACKS = 16;
    private static final int[] MONEY_SLOTS = {36, 37, 38, 39};
    private static final long[] MONEY_STEPS = {1, 10, 100, 1000};
    private static final int CLEAR = 45;
    private static final int MY_MONEY = 46;
    private static final int ACCEPT = 48;
    private static final int STATUS = 49;
    private static final int THEIR_MONEY = 51;
    private static final int THEIR_STATUS = 52;
    private static final int CANCEL = 53;
    /** After an offer changes nobody can accept for this long, so a last-second swap can't slip through. */
    private static final long LOCK_MS = 2000;
    private static final long REQUEST_MS = 60_000;
    /** How many trades a player's file remembers at least. */
    private static final int MARKS = 64;

    private final BeanBankPlugin plugin;
    private final NamespacedKey marks;
    private final Map<UUID, Side> open = new HashMap<>();
    private final Map<UUID, Request> requests = new HashMap<>();
    /** Tests replace this to stop the server between two steps. */
    static Consumer<String> step = s -> {};

    private record Request(UUID to, long until) {}

    private static final class Trade {
        Side a;
        Side b;
        long changedAt;
        boolean over;
    }

    private static final class Side implements InventoryHolder {
        final Player player;
        final Trade trade;
        /** Inventory slot to a picture of what is in it. */
        final TreeMap<Integer, ItemStack> offer = new TreeMap<>();
        long money;
        boolean accepted;
        /** The tick of the last click on an item. */
        int clicked;
        Inventory window;

        Side(Player player, Trade trade) {
            this.player = player;
            this.trade = trade;
        }

        Side other() {
            return trade.a == this ? trade.b : trade.a;
        }

        @Override
        public Inventory getInventory() {
            return window;
        }
    }

    Trades(BeanBankPlugin plugin) {
        this.plugin = plugin;
        this.marks = new NamespacedKey(plugin, "trades");
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::watch, 4L, 4L);
    }

    // ---- asking --------------------------------------------------------

    void ask(Player from, Player to) {
        String no = problem(from, to);
        if (no != null) {
            throw new Refused(no);
        }
        Request back = requests.get(to.getUniqueId());
        if (back != null && back.to.equals(from.getUniqueId()) && back.until > System.currentTimeMillis()) {
            requests.remove(to.getUniqueId());
            start(to, from);
            return;
        }
        requests.put(from.getUniqueId(), new Request(to.getUniqueId(), System.currentTimeMillis() + REQUEST_MS));
        plugin.tell(from, "You asked " + to.getName() + " to trade. They have a minute to answer.");
        String answer = "/trade " + from.getName();
        to.sendMessage(BeanBankPlugin.TAG.append(Component.text(from.getName(), NamedTextColor.YELLOW))
                .append(Component.text(" wants to trade with you. ", NamedTextColor.GRAY))
                .append(Component.text("[Open the trade]", NamedTextColor.GREEN, TextDecoration.BOLD).clickEvent(ClickEvent.runCommand(answer)))
                .append(Component.text(" or type " + answer, NamedTextColor.GRAY)));
        plugin.ding(to, "minecraft:block.note_block.bell", 1f);
    }

    private String problem(Player a, Player b) {
        if (a.equals(b)) {
            return "You can't trade with yourself.";
        }
        for (Player p : List.of(a, b)) {
            boolean me = p.equals(a);
            if (p.isDead()) {
                return me ? "You can't trade while you are dead." : p.getName() + " can't trade right now.";
            }
            if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) {
                return (me ? "You" : p.getName()) + " can only trade in survival mode.";
            }
            if (open.containsKey(p.getUniqueId())) {
                return (me ? "You are" : p.getName() + " is") + " already trading.";
            }
        }
        return tooFar(a, b) ? "You are too far from " + b.getName() + " to trade." : null;
    }

    private boolean tooFar(Player a, Player b) {
        double max = plugin.getConfig().getDouble("trade.max-distance", 0);
        return max > 0 && (!a.getWorld().equals(b.getWorld()) || a.getLocation().distanceSquared(b.getLocation()) > max * max);
    }

    private void start(Player a, Player b) {
        Trade t = new Trade();
        t.a = new Side(a, t);
        t.b = new Side(b, t);
        for (Side s : List.of(t.a, t.b)) {
            s.window = Bukkit.createInventory(s, SIZE, Component.text("You give  |  " + s.other().player.getName() + " gives"));
        }
        draw(t);
        for (Side s : List.of(t.a, t.b)) {
            if (s.player.openInventory(s.window) == null) {
                // Another plugin said no.
                cancel(t, "The trade window could not be opened.");
                return;
            }
            open.put(s.player.getUniqueId(), s);
            plugin.tell(s.player, "Click an item in your inventory to offer it. Everything stays with you until you both accept.");
        }
    }

    // ---- the window ----------------------------------------------------

    private void draw(Trade t) {
        draw(t.a);
        draw(t.b);
    }

    private static int offerSlot(int n, boolean mine) {
        return n / COLUMNS * 9 + n % COLUMNS + (mine ? 0 : 5);
    }

    private void draw(Side me) {
        Side they = me.other();
        ItemStack[] w = new ItemStack[SIZE];
        ItemStack gap = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        gap.editMeta(meta -> meta.setHideTooltip(true));
        for (int row = 0; row < 4; row++) {
            w[row * 9 + 4] = gap;
        }
        Arrays.fill(w, 40, 45, gap);
        w[47] = gap;
        w[50] = gap;
        int n = 0;
        for (ItemStack i : me.offer.values()) {
            w[offerSlot(n++, true)] = i.clone();
        }
        n = 0;
        for (ItemStack i : they.offer.values()) {
            w[offerSlot(n++, false)] = i.clone();
        }
        for (int i = 0; i < MONEY_SLOTS.length; i++) {
            ItemStack b = button(Material.GOLD_NUGGET, "Add " + plugin.money(MONEY_STEPS[i]), NamedTextColor.GOLD);
            b.setAmount(i + 1);
            w[MONEY_SLOTS[i]] = b;
        }
        w[CLEAR] = button(Material.BUCKET, "Take back all the " + plugin.manyName(), NamedTextColor.RED);
        w[MY_MONEY] = button(plugin.icon(), "You give " + plugin.money(me.money), NamedTextColor.GOLD,
                "You have " + plugin.money(plugin.bank().balance(Bank.account(me.player.getUniqueId()))));
        w[THEIR_MONEY] = button(plugin.icon(), they.player.getName() + " gives " + plugin.money(they.money), NamedTextColor.GOLD);
        w[ACCEPT] = me.accepted ? button(Material.LIME_CONCRETE, "You accepted", NamedTextColor.GREEN, "Click to take it back")
                : button(Material.YELLOW_CONCRETE, "Accept this trade", NamedTextColor.YELLOW, "Look at both sides first");
        w[STATUS] = button(Material.OAK_SIGN, "Left: what you give. Right: what you get.", NamedTextColor.WHITE,
                "Click items in your inventory to offer them.", "Click an offered item to take it back.");
        w[THEIR_STATUS] = they.accepted ? button(Material.LIME_CONCRETE, they.player.getName() + " accepted", NamedTextColor.GREEN)
                : button(Material.LIGHT_GRAY_CONCRETE, they.player.getName() + " has not accepted yet", NamedTextColor.GRAY);
        w[CANCEL] = button(Material.BARRIER, "Cancel the trade", NamedTextColor.RED);
        me.window.setContents(w);
    }

    private static ItemStack button(Material m, String name, NamedTextColor color, String... lore) {
        ItemStack i = new ItemStack(m);
        i.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            meta.lore(Arrays.stream(lore).map(l -> (Component) Component.text(l, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)).toList());
        });
        return i;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Side s)) {
            return;
        }
        e.setCancelled(true);
        Trade t = s.trade;
        if (t.over || !e.getWhoClicked().equals(s.player) || !(e.isLeftClick() || e.isRightClick())
                || e.getClick() == ClickType.DOUBLE_CLICK) { // Its two single clicks already counted.
            return;
        }
        if (e.getClickedInventory() == s.player.getInventory() || (e.getClickedInventory() == s.window && e.getSlot() < 36)) {
            // Moving an item on Bedrock arrives as two clicks at once, on where it was and where it should go.
            // Only the first one says what the player wants.
            int tick = Bukkit.getCurrentTick();
            boolean second = tick - s.clicked < 2;
            s.clicked = tick;
            if (second) {
                return;
            }
        }
        if (e.getClickedInventory() == s.player.getInventory()) {
            int slot = e.getSlot();
            ItemStack item = slot < 36 && slot >= 0 ? s.player.getInventory().getItem(slot) : null;
            if (item == null || item.isEmpty()) {
                return;
            }
            if (s.offer.containsKey(slot)) {
                s.offer.remove(slot);
            } else if (s.offer.size() < MAX_STACKS) {
                s.offer.put(slot, item.clone());
            } else {
                return;
            }
            changed(t);
            return;
        }
        if (e.getClickedInventory() != s.window) {
            return;
        }
        int raw = e.getSlot();
        if (raw < 36 && raw % 9 < COLUMNS) {
            int n = raw / 9 * COLUMNS + raw % 9;
            if (n < s.offer.size()) {
                s.offer.remove(List.copyOf(s.offer.keySet()).get(n));
                changed(t);
            }
            return;
        }
        for (int i = 0; i < MONEY_SLOTS.length; i++) {
            if (raw == MONEY_SLOTS[i]) {
                long more = Math.min(plugin.bank().balance(Bank.account(s.player.getUniqueId())), s.money + MONEY_STEPS[i]);
                if (more != s.money) {
                    s.money = more;
                    changed(t);
                }
                return;
            }
        }
        switch (raw) {
            case CLEAR -> {
                if (s.money > 0) {
                    s.money = 0;
                    changed(t);
                }
            }
            case ACCEPT -> accept(s);
            // The window may not be closed from inside a click.
            case CANCEL -> later(() -> cancel(t, s.player.getName() + " cancelled the trade."));
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Side) {
            e.setCancelled(true);
        }
    }

    private void changed(Trade t) {
        t.a.accepted = false;
        t.b.accepted = false;
        t.changedAt = System.currentTimeMillis();
        draw(t);
        for (Side s : List.of(t.a, t.b)) {
            plugin.ding(s.player, "minecraft:ui.button.click", 1.4f);
        }
    }

    private void accept(Side s) {
        Trade t = s.trade;
        if (s.accepted) {
            s.accepted = false;
            draw(t);
            return;
        }
        if (t.a.offer.isEmpty() && t.b.offer.isEmpty() && t.a.money == 0 && t.b.money == 0) {
            return;
        }
        if (System.currentTimeMillis() - t.changedAt < LOCK_MS) {
            plugin.tell(s.player, "The offer just changed. Look at it again, then accept.");
            return;
        }
        s.accepted = true;
        draw(t);
        plugin.ding(s.player, "minecraft:block.note_block.pling", 1.4f);
        if (t.a.accepted && t.b.accepted) {
            later(() -> finish(t));
        }
    }

    private void later(Runnable r) {
        plugin.getServer().getScheduler().runTask(plugin, r);
    }

    /** Makes the pictures match the real items again. False when something was different. */
    private boolean sync(Side s) {
        boolean same = true;
        for (int slot : List.copyOf(s.offer.keySet())) {
            ItemStack now = s.player.getInventory().getItem(slot);
            if (now == null || now.isEmpty()) {
                s.offer.remove(slot);
                same = false;
            } else if (!now.equals(s.offer.get(slot))) {
                s.offer.put(slot, now.clone());
                same = false;
            }
        }
        long have = plugin.bank().balance(Bank.account(s.player.getUniqueId()));
        if (s.money > have) {
            s.money = have;
            same = false;
        }
        return same;
    }

    private boolean stillGood(Trade t) {
        for (Side s : List.of(t.a, t.b)) {
            Player p = s.player;
            if (!p.isOnline() || p.isDead() || (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE)
                    || p.getOpenInventory().getTopInventory().getHolder(false) != s) {
                cancel(t, "The trade was cancelled.");
                return false;
            }
        }
        if (tooFar(t.a.player, t.b.player)) {
            cancel(t, "You are too far apart, so the trade was cancelled.");
            return false;
        }
        if (!(sync(t.a) & sync(t.b))) {
            changed(t);
            return false;
        }
        return true;
    }

    private void watch() {
        long now = System.currentTimeMillis();
        requests.values().removeIf(r -> r.until < now);
        for (Side s : List.copyOf(open.values())) {
            if (s == s.trade.a && !s.trade.over) {
                try {
                    stillGood(s.trade);
                } catch (BankException e) {
                    plugin.report(e);
                    cancel(s.trade, "The bank has a problem, so the trade was cancelled. You kept everything.");
                }
            }
        }
    }

    // ---- ending --------------------------------------------------------

    private void cancel(Trade t, String why) {
        if (t.over) {
            return;
        }
        end(t);
        for (Side s : List.of(t.a, t.b)) {
            if (s.player.isOnline()) {
                plugin.tell(s.player, why);
            }
        }
    }

    private void end(Trade t) {
        t.over = true;
        for (Side s : List.of(t.a, t.b)) {
            open.remove(s.player.getUniqueId(), s);
            if (s.player.isOnline() && s.player.getOpenInventory().getTopInventory().getHolder(false) == s) {
                s.player.closeInventory();
            }
        }
    }

    void cancelAll() {
        for (Side s : List.copyOf(open.values())) {
            cancel(s.trade, "The trade was cancelled.");
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof Side s && !s.trade.over) {
            s.trade.over = true;
            open.remove(s.trade.a.player.getUniqueId(), s.trade.a);
            open.remove(s.trade.b.player.getUniqueId(), s.trade.b);
            Side they = s.other();
            String why = s.player.getName() + " closed the trade.";
            plugin.tell(s.player, "The trade was cancelled. You kept everything.");
            if (plugin.isEnabled()) {
                later(() -> {
                    if (they.player.isOnline()) {
                        if (they.player.getOpenInventory().getTopInventory().getHolder(false) == they) {
                            they.player.closeInventory();
                        }
                        plugin.tell(they.player, why);
                    }
                });
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        requests.remove(e.getPlayer().getUniqueId());
        Side s = open.get(e.getPlayer().getUniqueId());
        if (s != null) {
            cancel(s.trade, e.getPlayer().getName() + " left.");
        }
    }

    // ---- the swap ------------------------------------------------------

    private void finish(Trade t) {
        if (t.over || !t.a.accepted || !t.b.accepted) {
            return;
        }
        try {
            if (!stillGood(t)) {
                return;
            }
            for (Side s : List.of(t.a, t.b)) {
                if (after(s.player, List.copyOf(s.offer.keySet()), List.copyOf(s.offer.values()), List.copyOf(s.other().offer.values())) == null) {
                    changed(t);
                    for (Side x : List.of(t.a, t.b)) {
                        plugin.tell(x.player, s.player.getName() + " has no room for all of that.");
                    }
                    return;
                }
            }
            swap(t);
        } catch (Refused e) {
            cancel(t, e.getMessage() + " You both kept everything.");
        } catch (BankException e) {
            plugin.report(e);
            cancel(t, "The bank has a problem, so the trade was cancelled. You both kept everything.");
        }
    }

    private void swap(Trade t) {
        boolean items = !t.a.offer.isEmpty() || !t.b.offer.isEmpty();
        String id = UUID.randomUUID().toString();
        Bank.Delivery forA = delivery(id + "/a", t.a);
        Bank.Delivery forB = delivery(id + "/b", t.b);
        if (items) {
            // From here on a crash finds both files exactly as they are now.
            save(t.a.player);
            save(t.b.player);
        }
        step.accept("saved");
        Bank bank = plugin.bank();
        try {
            bank.change(() -> {
                pay(bank, t.a);
                pay(bank, t.b);
                if (items) {
                    bank.openDelivery(forA);
                    bank.openDelivery(forB);
                }
            });
        } catch (BankException e) {
            // The disk may have failed after the change was already in. Only the file knows.
            if (!items || !bank.deliveryExists(forA.id())) {
                throw e;
            }
        }
        step.accept("booked");
        plugin.getLogger().info("Trade " + id + ": " + describe(t.a) + " / " + describe(t.b));
        end(t);
        if (items) {
            deliver(t.a.player, forA);
            step.accept("half");
            deliver(t.b.player, forB);
        }
        for (Side s : List.of(t.a, t.b)) {
            plugin.tell(s.player, "Trade done with " + s.other().player.getName() + ".");
            plugin.ding(s.player, "minecraft:entity.villager.yes", 1f);
        }
        step.accept("done");
    }

    private void pay(Bank bank, Side s) {
        if (s.money > 0) {
            bank.move(Bank.account(s.player.getUniqueId()), Bank.account(s.other().player.getUniqueId()), s.money, "TRADE",
                    "Trade with " + s.other().player.getName(), "Trade with " + s.player.getName());
        }
    }

    private static Bank.Delivery delivery(String id, Side s) {
        return new Bank.Delivery(id, s.player.getUniqueId(), List.copyOf(s.offer.keySet()),
                ItemStack.serializeItemsAsBytes(s.offer.values()), ItemStack.serializeItemsAsBytes(s.other().offer.values()));
    }

    private String describe(Side s) {
        List<String> parts = new ArrayList<>();
        s.offer.values().forEach(i -> parts.add(i.getAmount() + " " + i.getType().getKey().getKey()));
        if (s.money > 0) {
            parts.add(plugin.money(s.money));
        }
        return s.player.getName() + " gave " + (parts.isEmpty() ? "nothing" : String.join(", ", parts));
    }

    /** The player's 36 slots after giving and getting, or null when it does not fit. */
    private ItemStack[] after(Player p, List<Integer> slots, List<ItemStack> take, List<ItemStack> give) {
        ItemStack[] now = p.getInventory().getStorageContents();
        for (int i = 0; i < now.length; i++) {
            now[i] = now[i] == null ? null : now[i].clone();
        }
        for (int i = 0; i < take.size(); i++) {
            if (!remove(now, slots.get(i), take.get(i))) {
                // Only possible when the player's file was replaced by an older one.
                plugin.getLogger().severe("Trade recovery: " + p.getName() + " no longer has "
                        + take.get(i).getAmount() + " " + take.get(i).getType().getKey() + ", which they had already traded away.");
            }
        }
        Inventory box = Bukkit.createInventory(null, 36);
        box.setMaxStackSize(99);
        box.setContents(now);
        if (!box.addItem(give.stream().map(ItemStack::clone).toArray(ItemStack[]::new)).isEmpty()) {
            return null;
        }
        return box.getContents();
    }

    private static boolean remove(ItemStack[] from, int slot, ItemStack item) {
        if (slot < from.length && item.equals(from[slot])) {
            from[slot] = null;
            return true;
        }
        int left = item.getAmount();
        for (int i = 0; i < from.length && left > 0; i++) {
            if (from[i] != null && from[i].isSimilar(item)) {
                int n = Math.min(left, from[i].getAmount());
                left -= n;
                if (n == from[i].getAmount()) {
                    from[i] = null;
                } else {
                    from[i].setAmount(from[i].getAmount() - n);
                }
            }
        }
        return left == 0;
    }

    /** Puts one booked trade into the player's inventory and file. False when there is no room yet. */
    private boolean deliver(Player p, Bank.Delivery d) {
        try {
            List<String> done = p.getPersistentDataContainer().getOrDefault(marks, PersistentDataType.LIST.strings(), List.of());
            if (!done.contains(d.id())) {
                ItemStack[] next = after(p, d.slots(), List.of(ItemStack.deserializeItemsFromBytes(d.take())),
                        List.of(ItemStack.deserializeItemsFromBytes(d.give())));
                if (next == null) {
                    return false;
                }
                p.getInventory().setStorageContents(next);
                List<String> more = new ArrayList<>(done);
                more.add(d.id());
                // Marks of handovers that are still open in the database must stay, however many there are:
                // without its mark an open one would be done a second time on joining.
                List<String> open = plugin.bank().openDeliveries(p.getUniqueId()).stream().map(Bank.Delivery::id).toList();
                int recent = more.size() - MARKS;
                p.getPersistentDataContainer().set(marks, PersistentDataType.LIST.strings(),
                        IntStream.range(0, more.size()).filter(i -> i >= recent || open.contains(more.get(i))).mapToObj(more::get).toList());
                save(p);
                // It stays open in the database until the next join shows that the mark is really in the file.
            }
            return true;
        } catch (RuntimeException e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Trade " + d.id() + " could not be handed over to " + p.getName()
                    + ". It is tried again when they join.", e);
            later(() -> p.kick(Component.text("Please join again to finish your trade.")));
            return true;
        }
    }

    /** Finishes trades that were booked before a crash. */
    void recover(Player p, boolean tellIfNothing) {
        List<Bank.Delivery> waiting = plugin.bank().openDeliveries(p.getUniqueId());
        List<String> done = p.getPersistentDataContainer().getOrDefault(marks, PersistentDataType.LIST.strings(), List.of());
        int late = 0;
        for (Bank.Delivery d : waiting) {
            if (done.contains(d.id())) {
                if (!tellIfNothing) {
                    // Just joined, so the mark came from the file: this one is safe on the disk.
                    plugin.bank().closeDelivery(d.id());
                }
                continue;
            }
            if (p.isDead()) {
                return; // Items given now would be gone. onRespawn comes back here.
            }
            if (!deliver(p, d)) {
                plugin.tell(p, "A finished trade has items waiting for you. Make room, then type /trade claim.");
                return;
            }
            plugin.getLogger().info("Trade " + d.id() + " was finished for " + p.getName() + " after an interruption.");
            late++;
        }
        if (late > 0) {
            plugin.tell(p, "Your last trade was interrupted. It is finished now.");
        } else if (tellIfNothing) {
            plugin.tell(p, "No trades are waiting for you.");
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        later(() -> {
            if (e.getPlayer().isOnline() && !e.getPlayer().isDead()) {
                try {
                    if (plugin.bank().openDeliveries(e.getPlayer().getUniqueId()).size() > 0) {
                        recoverQuietly(e.getPlayer());
                    }
                } catch (BankException x) {
                    plugin.report(x);
                }
            }
        });
    }

    private void recoverQuietly(Player p) {
        List<String> done = p.getPersistentDataContainer().getOrDefault(marks, PersistentDataType.LIST.strings(), List.of());
        if (plugin.bank().openDeliveries(p.getUniqueId()).stream().anyMatch(d -> !done.contains(d.id()))) {
            recover(p, true);
        }
    }

    // ---- files ---------------------------------------------------------

    /** Writes the player's file and waits until it is on the disk. */
    private void save(Player p) {
        p.saveData();
        Path world = Bukkit.getWorldContainer().toPath().resolve(Bukkit.getWorlds().getFirst().getName());
        for (String dir : List.of("players/data", "playerdata")) {
            Path file = world.resolve(dir).resolve(p.getUniqueId() + ".dat");
            if (Files.exists(file)) {
                try (FileChannel f = FileChannel.open(file, StandardOpenOption.WRITE); FileChannel d = FileChannel.open(file.getParent())) {
                    f.force(true);
                    d.force(true);
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not make sure that " + file + " is on the disk: " + e);
                }
            }
        }
    }
}
