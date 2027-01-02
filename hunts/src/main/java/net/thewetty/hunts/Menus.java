package net.thewetty.hunts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Two small chest windows, because those look the same on Java and Bedrock. */
final class Menus implements Listener {
    private final HuntsPlugin plugin;

    Menus(HuntsPlugin plugin) {
        this.plugin = plugin;
    }

    static final class Window implements InventoryHolder {
        final Map<Integer, Consumer<Player>> buttons = new HashMap<>();
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    static Window window(int size, String title) {
        Window w = new Window();
        w.inventory = Bukkit.createInventory(w, size, Component.text(title));
        return w;
    }

    static Component plain(String text, NamedTextColor colour) {
        return Component.text(text, colour).decoration(TextDecoration.ITALIC, false);
    }

    static ItemStack icon(Material m, int count, Component name, List<Component> lore) {
        ItemStack s = new ItemStack(m, count);
        s.editMeta(meta -> {
            meta.displayName(name);
            meta.lore(lore);
        });
        return s;
    }

    void dangers(Player p, Site site) {
        Window w = window(9, "How dangerous?");
        int beaten = plugin.store.danger(p);
        int crew = plugin.crewNear(p).size();
        Material[] looks = {Material.LIME_CONCRETE, Material.YELLOW_CONCRETE, Material.ORANGE_CONCRETE, Material.RED_CONCRETE, Material.BLACK_CONCRETE};
        List<Hunt.Danger> all = plugin.dangers;
        for (int i = 0; i < Math.min(9, all.size()); i++) {
            Hunt.Danger d = all.get(i);
            String no = d.level() > beaten + 1 ? "Beat danger " + HuntsPlugin.roman(d.level() - 1) + " first."
                    : crew < d.crew() ? "Needs a crew of " + d.crew() + " here. You are " + crew + "." : null;
            List<Component> lore = new ArrayList<>();
            lore.add(plain("Heaviest hit: " + Math.round(d.heavy()) + " before armor", NamedTextColor.GRAY));
            lore.add(plain("Reward: " + shards(d.shards()) + " each", NamedTextColor.GRAY));
            if (no != null) {
                lore.add(plain(no, NamedTextColor.RED));
            }
            int slot = all.size() <= 5 ? 2 + i : i;
            w.inventory.setItem(slot, icon(no == null ? looks[Math.min(i, looks.length - 1)] : Material.GRAY_CONCRETE, d.level(),
                    plain("Danger " + HuntsPlugin.roman(d.level()), no == null ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY), lore));
            w.buttons.put(slot, who -> {
                who.closeInventory();
                plugin.begin(who, site, d);
            });
        }
        p.openInventory(w.inventory);
    }

    static String shards(int n) {
        return n + (n == 1 ? " shard" : " shards");
    }

    /** Meteors up to the normal limit. Above it shards, or dragonballs for the first steps (the row below). */
    void upgrade(Player p) {
        ItemStack held = p.getInventory().getItemInMainHand();
        Treasure t = plugin.treasure;
        int have = plugin.store.shards(p);
        int meteors = t.count(p, Treasure.Kind.METEOR);
        int balls = t.count(p, Treasure.Kind.DRAGONBALL);
        Map<Enchantment, Integer> on = held.isEmpty() || held.getType() == Material.ENCHANTED_BOOK ? Map.of() : held.getEnchantments();
        List<Enchantment> can = new ArrayList<>(plugin.gear.limits.keySet().stream().filter(on::containsKey).toList());
        // Those that stop at the normal limit, such as Thorns.
        on.forEach((e, level) -> {
            if (!can.contains(e) && level < e.getMaxLevel()) {
                can.add(e);
            }
        });
        if (can.isEmpty()) {
            p.sendMessage(plain("You have " + shards(have) + ", " + Treasure.Kind.METEOR.count(meteors) + " and " + Treasure.Kind.DRAGONBALL.count(balls)
                    + ". Hold an enchanted sword, bow, tool or piece of armor, then try again.", NamedTextColor.YELLOW));
            return;
        }
        Window w = window(18, "Upgrade (" + shards(have) + ")");
        ItemStack before = held.clone();
        for (int i = 0; i < Math.min(9, can.size()); i++) {
            Enchantment e = can.get(i);
            int level = on.get(e);
            if (level < e.getMaxLevel()) {
                int n = t.meteors(level);
                step(w, i, Material.ENCHANTED_BOOK, e, level, "Costs " + Treasure.Kind.METEOR.count(n) + ". You have " + meteors + ".", meteors >= n,
                        who -> buy(who, before, e, level, () -> t.count(who, Treasure.Kind.METEOR) >= n, () -> t.take(who, Treasure.Kind.METEOR, n)));
                continue;
            }
            int price = plugin.gear.price(e, level);
            if (price < 0) {
                w.inventory.setItem(i, icon(Material.BOOK, 1, e.displayName(level).color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                        List.of(plain("As high as it goes.", NamedTextColor.GREEN))));
                continue;
            }
            step(w, i, Material.ENCHANTED_BOOK, e, level, "Costs " + shards(price) + ". You have " + have + ".", have >= price,
                    who -> buy(who, before, e, level, () -> plugin.store.shards(who) >= price, () -> plugin.store.setShards(who, plugin.store.shards(who) - price)));
            int n = t.balls(level - e.getMaxLevel());
            if (n > 0) {
                step(w, i + 9, Treasure.Kind.DRAGONBALL.look, e, level, "Or pay " + Treasure.Kind.DRAGONBALL.count(n) + ". You have " + balls + ".", balls >= n,
                        who -> buy(who, before, e, level, () -> t.count(who, Treasure.Kind.DRAGONBALL) >= n, () -> t.take(who, Treasure.Kind.DRAGONBALL, n)));
            }
        }
        p.openInventory(w.inventory);
    }

    private static void step(Window w, int slot, Material look, Enchantment e, int level, String cost, boolean enough, Consumer<Player> does) {
        Component name = e.displayName(level).append(Component.text(" > ")).append(e.displayName(level + 1))
                .color(enough ? NamedTextColor.GOLD : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
        w.inventory.setItem(slot, icon(look, 1, name, List.of(plain(cost, enough ? NamedTextColor.GRAY : NamedTextColor.RED))));
        w.buttons.put(slot, does);
    }

    private void buy(Player p, ItemStack before, Enchantment e, int level, java.util.function.BooleanSupplier enough, Runnable pay) {
        ItemStack held = p.getInventory().getItemInMainHand();
        // Ask again at the last moment: the item or what pays for it may have changed while the window was open.
        if (!held.equals(before) || held.getAmount() != 1 || held.getEnchantmentLevel(e) != level) {
            p.closeInventory();
            p.sendMessage(plain("Hold just the one item you want to upgrade.", NamedTextColor.RED));
            return;
        }
        if (!enough.getAsBoolean()) {
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 1, 0.7f);
            return;
        }
        pay.run();
        Gear.set(held, e, level + 1);
        p.getInventory().setItemInMainHand(held);
        p.playSound(p, Sound.BLOCK_SMITHING_TABLE_USE, 1, 1);
        p.sendMessage(plain("Upgraded to ", NamedTextColor.GREEN).append(e.displayName(level + 1).color(NamedTextColor.GOLD)).append(Component.text(".")));
        upgrade(p);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Window w)) {
            return;
        }
        e.setCancelled(true);
        Consumer<Player> button = e.getClickedInventory() == w.inventory ? w.buttons.get(e.getSlot()) : null;
        // Not inside the click itself: the game doesn't allow closing or opening windows there.
        if (button != null && e.getWhoClicked() instanceof Player p) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline() && p.getOpenInventory().getTopInventory() == w.inventory) {
                    button.accept(p);
                }
            });
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder(false) instanceof Window) {
            e.setCancelled(true);
        }
    }
}
