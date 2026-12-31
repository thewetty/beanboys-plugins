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

    private static Window window(int size, String title) {
        Window w = new Window();
        w.inventory = Bukkit.createInventory(w, size, Component.text(title));
        return w;
    }

    static Component plain(String text, NamedTextColor colour) {
        return Component.text(text, colour).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack icon(Material m, int count, Component name, List<Component> lore) {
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

    void upgrade(Player p) {
        ItemStack held = p.getInventory().getItemInMainHand();
        int have = plugin.store.shards(p);
        Map<Enchantment, Integer> on = held.isEmpty() || held.getType() == Material.ENCHANTED_BOOK ? Map.of() : held.getEnchantments();
        List<Enchantment> can = plugin.gear.limits.keySet().stream().filter(on::containsKey).toList();
        if (can.isEmpty()) {
            p.sendMessage(plain("You have " + shards(have) + ". Hold an enchanted sword, bow, tool or piece of armor, then try again.", NamedTextColor.YELLOW));
            return;
        }
        Window w = window(9, "Upgrade (" + shards(have) + ")");
        ItemStack before = held.clone();
        for (int i = 0; i < Math.min(9, can.size()); i++) {
            Enchantment e = can.get(i);
            int level = on.get(e);
            int price = plugin.gear.price(e, level);
            Component name = (price > 0 ? e.displayName(level).append(Component.text(" > ")).append(e.displayName(level + 1)) : e.displayName(level))
                    .color(price > 0 && price <= have ? NamedTextColor.GOLD : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
            Component line = price == 0 ? plain("Bring it to the normal limit first.", NamedTextColor.RED) : price < 0 ? plain("As high as it goes.", NamedTextColor.GREEN)
                    : plain("Costs " + shards(price) + (price > have ? ". You have " + have + "." : "."), price > have ? NamedTextColor.RED : NamedTextColor.GRAY);
            w.inventory.setItem(i, icon(price > 0 ? Material.ENCHANTED_BOOK : Material.BOOK, 1, name, List.of(line)));
            if (price > 0) {
                w.buttons.put(i, who -> buy(who, before, e, level, price));
            }
        }
        p.openInventory(w.inventory);
    }

    private void buy(Player p, ItemStack before, Enchantment e, int level, int price) {
        ItemStack held = p.getInventory().getItemInMainHand();
        int have = plugin.store.shards(p);
        // Ask again at the last moment: the item or the shards may have changed while the window was open.
        if (!held.equals(before) || held.getAmount() != 1 || held.getEnchantmentLevel(e) != level) {
            p.closeInventory();
            p.sendMessage(plain("Hold just the one item you want to upgrade.", NamedTextColor.RED));
            return;
        }
        if (have < price) {
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 1, 0.7f);
            return;
        }
        plugin.store.setShards(p, have - price);
        Gear.set(held, e, level + 1);
        p.getInventory().setItemInMainHand(held);
        p.playSound(p, Sound.BLOCK_SMITHING_TABLE_USE, 1, 1);
        p.sendMessage(plain("Upgraded to ", NamedTextColor.GREEN).append(e.displayName(level + 1).color(NamedTextColor.GOLD)).append(Component.text(". " + shards(have - price) + " left.")));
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
