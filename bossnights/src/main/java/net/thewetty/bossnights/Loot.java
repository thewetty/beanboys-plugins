package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Why people turn up: a book one level above the normal limit, and potions nobody can brew. */
final class Loot implements Listener {
    private static final int MINUTE = 20 * 60;

    /** One of the boss's two books, and two of his potions. */
    static List<ItemStack> roll(Kind kind) {
        List<Enchantment> books = books(kind);
        List<ItemStack> loot = new ArrayList<>();
        loot.add(book(kind, books.get(ThreadLocalRandom.current().nextInt(books.size()))));
        loot.add(potion(kind));
        loot.add(potion(kind));
        return loot;
    }

    static List<Enchantment> books(Kind kind) {
        return switch (kind) {
            case SHADOW -> List.of(Enchantment.SHARPNESS, Enchantment.UNBREAKING);
            case JASPER -> List.of(Enchantment.FEATHER_FALLING, Enchantment.PROTECTION);
            case JIMMY -> List.of(Enchantment.LOOTING, Enchantment.SWIFT_SNEAK);
            case SUCKALOT -> List.of(Enchantment.EFFICIENCY, Enchantment.FORTUNE);
            case HOLLOW -> List.of(Enchantment.POWER, Enchantment.SMITE);
        };
    }

    private static ItemStack book(Kind kind, Enchantment enchantment) {
        ItemStack s = new ItemStack(Material.ENCHANTED_BOOK);
        s.editMeta(EnchantmentStorageMeta.class, m -> {
            m.addStoredEnchant(enchantment, enchantment.getMaxLevel() + 1, true);
            m.displayName(plain(switch (kind) {
                case SHADOW -> "Shadow's Chew Toy Manual";
                case JASPER -> "Jasper's Guide to Landing";
                case JIMMY -> "Jimmy's Book of Theft";
                case SUCKALOT -> "Sir Suckalot's Service Manual";
                case HOLLOW -> "The Hollow King's Grimoire";
            }, NamedTextColor.GOLD));
            m.lore(List.of(plain("One level above the normal limit.", NamedTextColor.LIGHT_PURPLE),
                    plain("Put it on your gear at an anvil.", NamedTextColor.GRAY)));
        });
        return s;
    }

    static String potionName(Kind kind) {
        return switch (kind) {
            case SHADOW -> "Bottled Zoomies";
            case JASPER -> "Nine Lives";
            case JIMMY -> "Jimmy's Secret Stash";
            case SUCKALOT -> "Turbo Mode";
            case HOLLOW -> "King's Last Breath";
        };
    }

    private static ItemStack potion(Kind kind) {
        ItemStack s = new ItemStack(Material.POTION);
        s.editMeta(PotionMeta.class, m -> {
            m.displayName(plain(potionName(kind), NamedTextColor.GOLD));
            m.setColor(Color.fromRGB(kind.colour.value()));
            switch (kind) {
                case SHADOW -> {
                    add(m, PotionEffectType.SPEED, 3, 8);
                    add(m, PotionEffectType.JUMP_BOOST, 2, 8);
                }
                case JASPER -> {
                    add(m, PotionEffectType.REGENERATION, 3, 1);
                    add(m, PotionEffectType.ABSORPTION, 4, 5);
                    add(m, PotionEffectType.RESISTANCE, 1, 5);
                }
                case JIMMY -> {
                    add(m, PotionEffectType.STRENGTH, 3, 5);
                    add(m, PotionEffectType.NIGHT_VISION, 1, 15);
                }
                case SUCKALOT -> {
                    add(m, PotionEffectType.HASTE, 3, 10);
                    add(m, PotionEffectType.SPEED, 2, 10);
                }
                case HOLLOW -> {
                    add(m, PotionEffectType.STRENGTH, 3, 8);
                    add(m, PotionEffectType.RESISTANCE, 2, 8);
                    add(m, PotionEffectType.FIRE_RESISTANCE, 1, 8);
                }
            }
        });
        return s;
    }

    private static void add(PotionMeta m, PotionEffectType type, int level, int minutes) {
        m.addCustomEffect(new PotionEffect(type, minutes * MINUTE, level - 1), true);
    }

    private static Component plain(String text, NamedTextColor colour) {
        return Component.text(text, colour).decoration(TextDecoration.ITALIC, false);
    }

    // ---- anvils ---------------------------------------------------------

    /**
     * An anvil cuts every enchantment back to the normal limit, so it would turn Sharpness VI into V. This puts the
     * extra level back. Two of the same don't stack any higher, and levels further up are left to the game.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack left = e.getInventory().getFirstItem();
        ItemStack right = e.getInventory().getSecondItem();
        if (left == null || left.isEmpty()) {
            return;
        }
        ItemStack result = e.getResult();
        boolean none = result == null || result.isEmpty();
        if (none) {
            // Usually "too expensive". A won book must still be usable, so allow it at the highest normal price.
            if (right == null || right.getType() != Material.ENCHANTED_BOOK || left.getAmount() != 1) {
                return;
            }
            result = left.clone();
        }
        boolean changed = false;
        for (ItemStack from : right == null || right.isEmpty() ? List.of(left) : List.of(left, right)) {
            for (Map.Entry<Enchantment, Integer> en : enchants(from).entrySet()) {
                Enchantment type = en.getKey();
                int level = en.getValue();
                if (level == type.getMaxLevel() + 1 && level > enchants(result).getOrDefault(type, 0) && fits(type, result)) {
                    set(result, type, level);
                    changed = true;
                }
            }
        }
        if (changed) {
            e.setResult(result);
            if (none) {
                e.getView().setRepairCost(39);
                e.getView().setRepairItemCountCost(1);
            }
        }
    }

    private static boolean fits(Enchantment type, ItemStack on) {
        return (on.getType() == Material.ENCHANTED_BOOK || type.canEnchantItem(on))
                && enchants(on).keySet().stream().noneMatch(o -> !o.equals(type) && o.conflictsWith(type));
    }

    private static Map<Enchantment, Integer> enchants(ItemStack s) {
        return s.getItemMeta() instanceof EnchantmentStorageMeta m ? m.getStoredEnchants() : s.getEnchantments();
    }

    private static void set(ItemStack s, Enchantment type, int level) {
        if (s.getItemMeta() instanceof EnchantmentStorageMeta m) {
            m.addStoredEnchant(type, level, true);
            s.setItemMeta(m);
        } else {
            s.addUnsafeEnchantment(type, level);
        }
    }
}
