package net.thewetty.beanbrew;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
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

/** The window that sells drinks. */
final class Cooler implements Listener {

    private static final int[][] SPOTS = {{}, {13}, {12, 14}, {11, 13, 15}, {10, 12, 14, 16}, {9, 11, 13, 15, 17}};

    private final BeanBrewPlugin plugin;

    private static final class Screen implements InventoryHolder {
        final Map<Integer, Map.Entry<Integer, Integer>> packs = new HashMap<>();
        final Drinks.Kind kind;
        int quietUntil = Bukkit.getCurrentTick() + 8;
        final Inventory window;

        Screen(Drinks.Kind kind, String title) {
            this.kind = kind;
            this.window = Bukkit.createInventory(this, 27, Component.text(title));
        }

        @Override
        public Inventory getInventory() {
            return window;
        }
    }

    Cooler(BeanBrewPlugin plugin) {
        this.plugin = plugin;
    }

    void open(Player p) {
        if (!plugin.isOpen()) {
            plugin.tell(p, "The cooler is closed right now.");
            return;
        }
        Drinks.Kind kind = plugin.kindFor(p);
        Screen s = new Screen(kind, "The Cooler: " + plugin.name(kind));
        ItemStack ice = new ItemStack(Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        ice.editMeta(m -> m.setHideTooltip(true));
        for (int i = 0; i < 27; i++) {
            s.window.setItem(i, ice);
        }
        List<Map.Entry<Integer, Integer>> packs = new ArrayList<>(packs().entrySet());
        int[] spots = SPOTS[packs.size()];
        for (int i = 0; i < spots.length; i++) {
            int n = packs.get(i).getKey();
            int price = packs.get(i).getValue();
            String title = n == 1 ? "One " + plugin.name(kind) : n == 6 ? "Six-pack of " + plugin.name(kind) : n + " rack of " + plugin.name(kind);
            ItemStack icon = Drinks.picture(kind, title, price + " " + plugin.money(), "Click to buy");
            icon.setData(DataComponentTypes.MAX_STACK_SIZE, 64); // Only to write the number on it.
            icon.setAmount(n);
            s.window.setItem(spots[i], icon);
            s.packs.put(spots[i], packs.get(i));
        }
        s.window.setItem(22, info(p, kind));
        p.openInventory(s.window);
    }

    private ItemStack info(Player p, Drinks.Kind kind) {
        ItemStack item = new ItemStack(Material.OAK_SIGN);
        List<Component> lore = new ArrayList<>();
        lore.add(line("Each one lasts " + BeanBrewPlugin.time(plugin.buzz().secondsPerCan()) + " and they add up:"));
        lore.add(line("1: speed   2: haste   3: jump   4: extra hearts"));
        if (kind == Drinks.Kind.BEER) {
            lore.add(line(plugin.buzz().tooMany() + " or more: a bad idea"));
        }
        lore.add(line("Milk clears it all."));
        lore.add(line("You have had " + plugin.total(p, kind) + " so far."));
        item.editMeta(m -> {
            m.displayName(Drinks.plain("What it does", NamedTextColor.WHITE));
            m.lore(lore);
        });
        return item;
    }

    private static Component line(String text) {
        return Drinks.plain(text, NamedTextColor.GRAY);
    }

    /** How many in a pack and its price, smallest first. Nonsense in the settings is left out. */
    private TreeMap<Integer, Integer> packs() {
        TreeMap<Integer, Integer> packs = new TreeMap<>();
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("packs");
        if (c != null) {
            for (String key : c.getKeys(false)) {
                try {
                    int n = Integer.parseInt(key);
                    int price = c.getInt(key);
                    if (n >= 1 && n <= 64 && price >= 1 && packs.size() < SPOTS.length - 1) {
                        packs.put(n, price);
                    }
                } catch (NumberFormatException e) {
                    plugin.getLogger().warning("packs: \"" + key + "\" is not a number.");
                }
            }
        }
        return packs;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Screen s)) {
            return;
        }
        e.setCancelled(true);
        int tick = Bukkit.getCurrentTick();
        if (!(e.isLeftClick() || e.isRightClick()) || e.getClick() == ClickType.DOUBLE_CLICK || tick < s.quietUntil
                || e.getClickedInventory() != s.window || !(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        // On Bedrock one tap can arrive as two clicks at once.
        s.quietUntil = tick + 2;
        Map.Entry<Integer, Integer> pack = s.packs.get(e.getSlot());
        if (pack == null) {
            return;
        }
        // Inventories may not be changed from inside a click.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder(false) == s) {
                buy(p, s, pack.getKey(), pack.getValue());
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) {
            e.setCancelled(true);
        }
    }

    private void buy(Player p, Screen s, int n, int price) {
        // The list or the day may have changed while the window was open.
        if (!plugin.isOpen() || plugin.kindFor(p) != s.kind) {
            p.closeInventory();
            plugin.tell(p, "The cooler was just restocked. Open it again.");
            return;
        }
        if (p.isDead() || (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE)) {
            plugin.tell(p, "The cooler only works in survival mode.");
            return;
        }
        ItemStack one = plugin.drinks().make(s.kind, 1);
        if (room(p, one) < n) {
            plugin.tell(p, "Make some room in your inventory first.");
            return;
        }
        String what = n == 1 ? plugin.name(s.kind) : n + " " + plugin.name(s.kind);
        String no = take(p, price, "Bought " + what);
        if (no != null) {
            plugin.tell(p, no);
            plugin.sound(p, "minecraft:entity.villager.no", 1f);
            return;
        }
        for (int left = n; left > 0; left -= Drinks.STACK) {
            p.getInventory().addItem(plugin.drinks().make(s.kind, Math.min(left, Drinks.STACK))).values()
                    .forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest, i -> i.setOwner(p.getUniqueId())));
        }
        // The bank is already on disk. Save the player too, so a crash now can't take the drinks away.
        p.saveData();
        plugin.getLogger().info(p.getName() + " bought " + what + " for " + price);
        plugin.tell(p, "You bought " + what + ". Cheers!");
        plugin.sound(p, "minecraft:block.glass.place", 1.6f);
    }

    private static int room(Player p, ItemStack one) {
        int room = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            if (item == null || item.isEmpty()) {
                room += Drinks.STACK;
            } else if (item.isSimilar(one)) {
                room += Math.max(0, Drinks.STACK - item.getAmount());
            }
        }
        return room;
    }

    /** Takes the money through BeanBank's own command. Returns null when it was paid, or the reason why not. */
    private String take(Player p, int price, String why) {
        StringBuilder answer = new StringBuilder();
        Bukkit.dispatchCommand(Bukkit.createCommandSender(c -> answer.append(PlainTextComponentSerializer.plainText().serialize(c)).append('\n')),
                "beanbank:bank take " + p.getUniqueId() + " " + price + " " + why);
        String said = answer.toString();
        if (said.contains(" now has ")) {
            return null;
        }
        if (said.contains("not enough")) {
            return "That costs " + price + " " + plugin.money() + ", and you don't have that many. /bank shows what you have.";
        }
        plugin.getLogger().warning("BeanBank did not take the money: " + said.strip());
        return "The bank has a problem right now. Nothing was bought.";
    }

    void closeAll() {
        for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Screen) {
                p.closeInventory();
            }
        }
    }
}
