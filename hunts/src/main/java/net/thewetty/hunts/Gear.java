package net.thewetty.hunts;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

/** Levels above the normal limit: what they cost, how far they go, and what they are worth inside a hunt. */
final class Gear implements Listener {
    private static final Set<String> WEAPON = Set.of("sharpness", "smite", "bane_of_arthropods", "power", "impaling", "density");

    private final HuntsPlugin plugin;
    /** Enchantment: how many levels above normal it may go. */
    final Map<Enchantment, Integer> limits = new LinkedHashMap<>();
    private List<Integer> costs = List.of();

    Gear(HuntsPlugin plugin) {
        this.plugin = plugin;
    }

    void read() {
        limits.clear();
        costs = plugin.getConfig().getIntegerList("costs");
        Registry<Enchantment> known = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("upgrades");
        for (String name : c == null ? List.<String>of() : List.copyOf(c.getKeys(false))) {
            NamespacedKey k = NamespacedKey.fromString(name);
            Enchantment e = k == null ? null : known.get(k);
            if (e == null) {
                plugin.getLogger().info("Hunts: no enchantment \"" + name + "\" on this server, skipped.");
            } else {
                limits.put(e, Math.min(c.getInt(name), costs.size()));
            }
        }
    }

    /** Shards for the next level, 0 if the item isn't at the normal limit yet, -1 if it can't go higher. */
    int price(Enchantment e, int level) {
        int above = level - e.getMaxLevel();
        return above < 0 ? 0 : above >= limits.getOrDefault(e, 0) ? -1 : costs.get(above);
    }

    double weaponFactor(ItemStack weapon) {
        int most = 0;
        for (Map.Entry<Enchantment, Integer> en : weapon == null ? Map.<Enchantment, Integer>of().entrySet() : weapon.getEnchantments().entrySet()) {
            if (WEAPON.contains(en.getKey().getKey().getKey())) {
                most = Math.max(most, extra(en.getKey(), en.getValue()));
            }
        }
        return 1 + most * plugin.getConfig().getDouble("weapon-bonus");
    }

    double armorFactor(Player p) {
        int sum = 0;
        for (ItemStack piece : p.getInventory().getArmorContents()) {
            if (piece != null && !piece.isEmpty()) {
                sum += extra(Enchantment.PROTECTION, piece.getEnchantmentLevel(Enchantment.PROTECTION));
            }
        }
        return Math.max(0.1, 1 - sum * plugin.getConfig().getDouble("armor-bonus"));
    }

    private int extra(Enchantment e, int level) {
        return Math.clamp(level - e.getMaxLevel(), 0, limits.getOrDefault(e, 0));
    }

    /**
     * Anvils cut levels back to the normal limit. BossNights puts the first extra level back, at HIGH, and this puts back
     * whatever the item had, up to the limit here. Two of the same never add up to more.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack left = e.getInventory().getFirstItem();
        ItemStack result = e.getResult();
        if (left == null || left.isEmpty() || result == null || result.isEmpty()) {
            return;
        }
        ItemStack right = e.getInventory().getSecondItem();
        Map<Enchantment, Integer> want = new HashMap<>();
        for (ItemStack from : right == null || right.isEmpty() ? List.of(left) : List.of(left, right)) {
            enchants(from).forEach((type, level) -> {
                if (level > type.getMaxLevel() && level <= type.getMaxLevel() + limits.getOrDefault(type, 0)) {
                    want.merge(type, level, Math::max);
                }
            });
        }
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> w : want.entrySet()) {
            // Only what the anvil itself put on the result: that already means it fits.
            int now = enchants(result).getOrDefault(w.getKey(), 0);
            if (now > 0 && now < w.getValue()) {
                set(result, w.getKey(), w.getValue());
                changed = true;
            }
        }
        if (changed) {
            e.setResult(result);
        }
    }

    static Map<Enchantment, Integer> enchants(ItemStack s) {
        return s.getType() == Material.ENCHANTED_BOOK && s.getItemMeta() instanceof EnchantmentStorageMeta m ? m.getStoredEnchants() : s.getEnchantments();
    }

    static void set(ItemStack s, Enchantment type, int level) {
        if (s.getItemMeta() instanceof EnchantmentStorageMeta m) {
            m.addStoredEnchant(type, level, true);
            s.setItemMeta(m);
        } else {
            s.addUnsafeEnchantment(type, level);
        }
    }
}
