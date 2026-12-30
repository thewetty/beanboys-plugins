package net.thewetty.beanbank;

import io.papermc.paper.text.PaperComponents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

/**
 * A shop between players that works while the seller is away.
 *
 * <p>A stack for sale is out of the seller's inventory and in the database. Putting it there, buying it and taking it
 * back each go through {@link Handover}, in the same transaction as the money.
 */
final class Market implements Listener {

    private static final int SIZE = 54;
    private static final int PAGE = 45;
    private static final long MAX_PRICE = 1_000_000_000L;
    /** A new screen ignores clicks for this long, so a double click can't buy what it opened. */
    private static final int WAIT_TICKS = 8;
    private static final long ANNOUNCE_MS = 120_000;

    private final BeanBankPlugin plugin;
    private final Map<UUID, Long> announced = new HashMap<>();

    /** One open window. Every button is a slot with something to do. */
    private static final class Screen implements InventoryHolder {
        final Player player;
        final Map<Integer, Runnable> buttons = new HashMap<>();
        /** Whether clicking an item in the player's own inventory puts it up for sale. */
        boolean sells;
        int quietUntil = Bukkit.getCurrentTick() + WAIT_TICKS;
        Inventory window;

        Screen(Player player, String title) {
            this.player = player;
            this.window = Bukkit.createInventory(this, SIZE, Component.text(title));
        }

        void put(int slot, ItemStack item, Runnable click) {
            window.setItem(slot, item);
            if (click == null) {
                buttons.remove(slot);
            } else {
                buttons.put(slot, click);
            }
        }

        @Override
        public Inventory getInventory() {
            return window;
        }
    }

    Market(BeanBankPlugin plugin) {
        this.plugin = plugin;
    }

    // ---- clicks --------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Screen s)) {
            return;
        }
        e.setCancelled(true);
        int tick = Bukkit.getCurrentTick();
        if (!(e.isLeftClick() || e.isRightClick()) || e.getClick() == ClickType.DOUBLE_CLICK || tick < s.quietUntil) {
            return;
        }
        // Moving an item on Bedrock arrives as two clicks at once. Only the first one counts.
        s.quietUntil = tick + 2;
        Runnable todo = null;
        if (e.getClickedInventory() == s.window) {
            todo = s.buttons.get(e.getSlot());
        } else if (e.getClickedInventory() == s.player.getInventory() && s.sells && e.getSlot() < 36 && e.getCurrentItem() != null
                && !e.getCurrentItem().isEmpty()) {
            int slot = e.getSlot();
            todo = () -> price(s.player, slot);
        }
        if (todo == null) {
            return;
        }
        Runnable run = todo;
        plugin.ding(s.player, "minecraft:ui.button.click", 1.4f);
        // Inventories may not be changed from inside a click.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!s.player.isOnline() || s.player.getOpenInventory().getTopInventory().getHolder(false) != s) {
                return;
            }
            safely(s.player, run);
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) {
            e.setCancelled(true);
        }
    }

    private void safely(Player p, Runnable run) {
        try {
            run.run();
        } catch (Refused e) {
            p.closeInventory();
            plugin.tell(p, e.getMessage());
        } catch (BankException e) {
            plugin.report(e);
            p.closeInventory();
            plugin.tell(p, "The bank has a problem right now. Nothing was changed.");
        }
    }

    void closeAll() {
        for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Screen) {
                p.closeInventory();
            }
        }
    }

    boolean isOpen() {
        return plugin.getConfig().getBoolean("market.enabled", true);
    }

    /** With the market switched off, everyone can still take back what they were selling. */
    private void checkOpen() {
        if (!isOpen()) {
            throw new Refused("The market is closed. /market mine gives you back anything you were selling.");
        }
    }

    // ---- looking around ------------------------------------------------

    void browse(Player p, String search) {
        checkOpen();
        list(p, false, search, Bank.Sort.NEWEST, 0);
    }

    void mine(Player p) {
        list(p, true, null, Bank.Sort.NEWEST, 0);
    }

    private void list(Player p, boolean mine, String search, Bank.Sort sort, int page) {
        UUID seller = mine ? p.getUniqueId() : null;
        int count = plugin.bank().countListings(seller, search);
        int pages = Math.max(1, (count + PAGE - 1) / PAGE);
        int at = Math.clamp(page, 0, pages - 1);
        Screen s = new Screen(p, mine ? "What you are selling" : search != null ? "Bean Market: " + search : "Bean Market");
        s.sells = isOpen();
        int slot = 0;
        for (Bank.Listing l : plugin.bank().listings(seller, search, sort, PAGE, at * PAGE)) {
            boolean own = l.seller().equals(p.getUniqueId());
            s.put(slot++, onShelf(l, own ? "Click to take it back" : "Click to buy", p), () -> look(p, l.id(), () -> list(p, mine, search, sort, at)));
        }
        if (count == 0) {
            s.put(22, Trades.button(Material.PAPER, mine ? "You are not selling anything" : search != null ? "Nobody is selling that" : "The market is empty",
                    NamedTextColor.YELLOW, "Click an item in your inventory", "to put it up for sale."), null);
        }
        for (int i = PAGE; i < SIZE; i++) {
            s.put(i, Trades.gap(), null);
        }
        if (at > 0) {
            s.put(45, Trades.button(Material.ARROW, "Back a page", NamedTextColor.WHITE), () -> list(p, mine, search, sort, at - 1));
        }
        s.put(47, Trades.button(Material.HOPPER, "Sorted by: " + sort.name().toLowerCase(Locale.ROOT), NamedTextColor.WHITE, "Click to change"),
                () -> list(p, mine, search, Bank.Sort.values()[(sort.ordinal() + 1) % Bank.Sort.values().length], 0));
        s.put(48, Trades.button(plugin.icon(), "You have " + plugin.money(plugin.balance(p)), NamedTextColor.GOLD), null);
        s.put(49, Trades.button(Material.OAK_SIGN, "How to sell", NamedTextColor.WHITE, "Click an item in your inventory and set a price.",
                "It sells while you are away, and the", plugin.manyName() + " go straight to your bank."), null);
        if (mine || search != null) {
            s.put(50, Trades.button(Material.CHEST, "See everything for sale", NamedTextColor.AQUA), () -> browse(p, null));
        } else {
            s.put(50, Trades.button(Material.ENDER_CHEST, "What you are selling", NamedTextColor.AQUA), () -> mine(p));
        }
        s.put(51, Trades.button(Material.BARRIER, "Close", NamedTextColor.RED), p::closeInventory);
        if (at < pages - 1) {
            s.put(53, Trades.button(Material.ARROW, "Next page (" + (at + 1) + " of " + pages + ")", NamedTextColor.WHITE),
                    () -> list(p, mine, search, sort, at + 1));
        }
        p.openInventory(s.window);
    }

    /** The item as it is, with its price written under everything it already says. */
    private ItemStack onShelf(Bank.Listing l, String hint, Player viewer) {
        ItemStack item = ItemStack.deserializeBytes(l.item());
        List<Component> lore = new ArrayList<>(item.lore() == null ? List.of() : item.lore());
        lore.add(line(plugin.money(l.price()) + (item.getAmount() > 1 ? " for all " + item.getAmount() : ""), NamedTextColor.GOLD));
        lore.add(line("Sold by " + l.sellerName(), NamedTextColor.GRAY));
        if (hint != null) {
            lore.add(line(hint, NamedTextColor.GREEN));
        }
        if (viewer.hasPermission("beanbank.admin")) {
            lore.add(line("Number " + l.id(), NamedTextColor.DARK_GRAY));
        }
        item.lore(lore);
        return item;
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /** One listing, with a button to buy it or take it back. */
    private void look(Player p, long id, Runnable back) {
        Bank.Listing l = plugin.bank().listing(id);
        if (l == null) {
            plugin.tell(p, "That is not for sale any more.");
            back.run();
            return;
        }
        boolean own = l.seller().equals(p.getUniqueId());
        long have = plugin.balance(p);
        Screen s = new Screen(p, own ? "Take this back?" : "Buy this?");
        fill(s);
        s.put(13, onShelf(l, null, p), null);
        s.put(30, Trades.button(Material.ARROW, "Back", NamedTextColor.WHITE), back);
        if (own) {
            s.put(32, Trades.button(Material.LIME_CONCRETE, "Take it back", NamedTextColor.GREEN), () -> takeBack(p, l));
        } else if (have < l.price()) {
            s.put(32, Trades.button(Material.RED_CONCRETE, "You need " + plugin.money(l.price() - have) + " more", NamedTextColor.RED,
                    "You have " + plugin.money(have)), null);
        } else {
            s.put(32, Trades.button(Material.LIME_CONCRETE, "Buy for " + plugin.money(l.price()), NamedTextColor.GREEN,
                    "You have " + plugin.money(have)), () -> buy(p, l));
        }
        p.openInventory(s.window);
    }

    private static void fill(Screen s) {
        for (int i = 0; i < SIZE; i++) {
            s.put(i, Trades.gap(), null);
        }
    }

    // ---- the price screen ----------------------------------------------

    void price(Player p, int slot) {
        ItemStack item = p.getInventory().getItem(slot);
        checkSeller(p, item);
        Screen s = new Screen(p, "Set a price for all of it");
        drawPrice(s, slot, item.clone(), 0);
        p.openInventory(s.window);
    }

    private void drawPrice(Screen s, int slot, ItemStack item, long price) {
        fill(s);
        s.put(13, item, null);
        long[] steps = {1, 10, 100, 1000};
        for (int i = 0; i < steps.length; i++) {
            long step = steps[i];
            ItemStack more = Trades.button(Material.GOLD_NUGGET, "+ " + BeanBankPlugin.number(step), NamedTextColor.GOLD);
            more.setAmount(i + 1);
            s.put(23 + i, more, () -> drawPrice(s, slot, item, Math.min(MAX_PRICE, price + step)));
            ItemStack less = Trades.button(Material.IRON_NUGGET, "- " + BeanBankPlugin.number(step), NamedTextColor.GRAY);
            less.setAmount(i + 1);
            s.put(21 - i, less, () -> drawPrice(s, slot, item, Math.max(0, price - step)));
        }
        s.put(22, Trades.button(plugin.icon(), "Price: " + plugin.money(price), NamedTextColor.GOLD,
                "For " + (item.getAmount() > 1 ? "all " + item.getAmount() : "this item")), null);
        s.put(39, Trades.button(Material.ARROW, "Back", NamedTextColor.WHITE), () -> browse(s.player, null));
        s.put(41, price < 1 ? Trades.button(Material.LIGHT_GRAY_CONCRETE, "Set a price first", NamedTextColor.GRAY)
                : Trades.button(Material.LIME_CONCRETE, "Sell for " + plugin.money(price), NamedTextColor.GREEN,
                        "It leaves your inventory now.", "You can take it back any time."),
                price < 1 ? null : () -> {
                    sell(s.player, slot, item, price);
                    mine(s.player);
                });
    }

    // ---- selling, buying, taking back ----------------------------------

    private void checkSeller(Player p, ItemStack item) {
        checkOpen();
        checkPlayer(p);
        if (item == null || item.isEmpty()) {
            throw new Refused("Hold the items you want to sell, then type /market sell <price>.");
        }
        int max = plugin.getConfig().getInt("market.max-per-player", 27);
        if (plugin.bank().countListings(p.getUniqueId(), null) >= max) {
            throw new Refused("You already have " + max + " things for sale. Take something back first with /market mine.");
        }
    }

    private static void checkPlayer(Player p) {
        if (p.isDead() || !BeanBankPlugin.plays(p)) {
            throw new Refused("The market only works in survival mode.");
        }
    }

    void sell(Player p, int slot, ItemStack expected, long price) {
        ItemStack item = p.getInventory().getItem(slot);
        checkSeller(p, item);
        if (!item.equals(expected)) {
            throw new Refused("Your items changed, so nothing was put up for sale.");
        }
        if (price < 1 || price > MAX_PRICE) {
            throw new Refused("The price must be between 1 and " + BeanBankPlugin.number(MAX_PRICE) + ".");
        }
        ItemStack goods = item.clone();
        plugin.handover().exchange(p, List.of(slot), List.of(goods), List.of(),
                () -> plugin.bank().addListing(p.getUniqueId(), goods.serializeAsBytes(), words(goods), price));
        String what = name(goods);
        plugin.getLogger().info("Market: " + p.getName() + " sells " + what + " for " + plugin.money(price));
        plugin.tell(p, "Your " + what + " is for sale for " + plugin.money(price) + ". You get the money even when you are away.");
        announce(p, what, price);
    }

    private void announce(Player p, String what, long price) {
        long now = System.currentTimeMillis();
        if (!plugin.getConfig().getBoolean("market.announce", true) || now - announced.getOrDefault(p.getUniqueId(), 0L) < ANNOUNCE_MS) {
            return;
        }
        announced.put(p.getUniqueId(), now);
        Component line = BeanBankPlugin.TAG.append(Component.text(p.getName() + " is selling " + what + " for " + plugin.money(price) + ". ", NamedTextColor.GRAY))
                .append(Component.text("/market", NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand("/market")));
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(p)) {
                other.sendMessage(line);
            }
        }
    }

    private void buy(Player p, Bank.Listing l) {
        checkOpen();
        checkPlayer(p);
        ItemStack goods = ItemStack.deserializeBytes(l.item());
        String what = name(goods);
        String seller = plugin.bank().name(l.seller());
        plugin.handover().exchange(p, List.of(), List.of(), List.of(goods), () -> {
            plugin.bank().closeListing(l.id(), p.getUniqueId());
            plugin.bank().move(Bank.account(p.getUniqueId()), Bank.account(l.seller()), l.price(), "MARKET",
                    "Bought " + what + " from " + seller, p.getName() + " bought your " + what);
        });
        p.closeInventory();
        plugin.getLogger().info("Market: " + p.getName() + " bought " + what + " from " + seller + " for " + plugin.money(l.price()));
        plugin.tell(p, "You bought " + what + " for " + plugin.money(l.price()) + ". You have " + plugin.money(plugin.balance(p)) + " left.");
        plugin.ding(p, "minecraft:entity.villager.yes", 1f);
        Player s = Bukkit.getPlayer(l.seller());
        if (s != null) {
            plugin.tell(s, p.getName() + " bought your " + what + ". " + plugin.signed(l.price()) + ".");
            plugin.ding(s, "minecraft:entity.experience_orb.pickup", 1f);
        }
    }

    private void takeBack(Player p, Bank.Listing l) {
        checkPlayer(p);
        ItemStack goods = ItemStack.deserializeBytes(l.item());
        plugin.handover().exchange(p, List.of(), List.of(), List.of(goods), () -> plugin.bank().closeListing(l.id(), null));
        plugin.tell(p, "You took back your " + name(goods) + ".");
        mine(p);
    }

    /** For ops: takes a listing off the market. The item goes back to its seller, now or when they next join. */
    void remove(Player op, long id) {
        Bank.Listing l = plugin.bank().listing(id);
        if (l == null) {
            throw new Refused("There is no listing number " + id + ".");
        }
        ItemStack goods = ItemStack.deserializeBytes(l.item());
        plugin.bank().change(() -> {
            plugin.bank().closeListing(id, null);
            plugin.bank().openDelivery(new Bank.Delivery(UUID.randomUUID().toString(), l.seller(), List.of(),
                    ItemStack.serializeItemsAsBytes(List.of()), ItemStack.serializeItemsAsBytes(List.of(goods))));
        });
        plugin.getLogger().info("Market: " + op.getName() + " removed " + name(goods) + " of " + l.sellerName());
        plugin.tell(op, "Removed. " + l.sellerName() + " gets the " + name(goods) + " back.");
        Player s = Bukkit.getPlayer(l.seller());
        if (s != null) {
            plugin.tell(s, "Your " + name(goods) + " was taken off the market.");
            plugin.handover().recover(s, true);
        }
    }

    // ---- names ---------------------------------------------------------

    @SuppressWarnings("deprecation")
    private static String plain(Component c) {
        return PaperComponents.plainTextSerializer().serialize(c);
    }

    private static String name(ItemStack i) {
        return (i.getAmount() > 1 ? i.getAmount() + " " : "") + plain(i.effectiveName());
    }

    /** What /market search looks through: the shown name, the item's own name and its enchantments. */
    private static String words(ItemStack i) {
        StringBuilder out = new StringBuilder(plain(i.effectiveName())).append(' ').append(i.getType().getKey().getKey().replace('_', ' '));
        Map<Enchantment, Integer> all = new HashMap<>(i.getEnchantments());
        if (i.getItemMeta() instanceof EnchantmentStorageMeta book) {
            all.putAll(book.getStoredEnchants());
        }
        all.keySet().forEach(e -> out.append(' ').append(e.getKey().getKey().replace('_', ' ')));
        return out.toString().toLowerCase(Locale.ROOT);
    }
}
