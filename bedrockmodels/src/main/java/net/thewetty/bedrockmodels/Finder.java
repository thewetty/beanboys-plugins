package net.thewetty.bedrockmodels;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Recognises what the other plugins have built from displays, without those plugins knowing about this one. */
final class Finder {
    static final String BOSS = "bossnights_boss";
    static final String COMPANION = "bossnights_companion";

    private Finder() {}

    /** The model name of a wing or backpack, or null. All four wing pieces are one model here. */
    static String cosmetic(ItemDisplay d) {
        ItemStack stack = d.getItemStack();
        ItemMeta meta = stack.isEmpty() ? null : stack.getItemMeta();
        if (meta == null || !meta.hasItemModel()) {
            return null;
        }
        NamespacedKey key = meta.getItemModel();
        if (!key.getNamespace().equals("dragonwings")) {
            return null;
        }
        return key.getKey().startsWith("wing_") ? "wings" : key.getKey();
    }

    /** One display that stands for a whole model: a pedestal, its badge, or something thrown. Null for the rest. */
    static String single(Display d) {
        float width = d.getTransformation().getScale().x();
        float height = d.getTransformation().getScale().y();
        if (d instanceof BlockDisplay b) {
            return b.getBlock().getMaterial() == Material.POLISHED_BLACKSTONE && near(width, 1) && near(height, 0.12f) ? "pedestal" : null;
        }
        if (d instanceof ItemDisplay i && !i.getItemStack().isEmpty() && cosmetic(i) == null) {
            String item = i.getItemStack().getType().getKey().getKey();
            if (i.getBillboard() == Display.Billboard.CENTER && near(width, 1.3f)) {
                return "thrown_" + item;
            }
            if (near(width, 0.5f) && near(d.getTransformation().getScale().z(), 0.02f)) {
                return "badge_" + item;
            }
        }
        return null;
    }

    /** An item with a look from a Java resource pack. Bedrock has no picture for it. */
    static boolean ownModel(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        return meta != null && meta.hasItemModel() && !meta.getItemModel().getNamespace().equals("minecraft");
    }

    /** Which companion these blocks make, or null for one this plugin has no model of. */
    static String companion(List<BlockDisplay> parts) {
        String model = look(parts);
        int expected = model == null ? 0 : switch (model) {
            case "mini_hollow" -> 3;
            case "mini_jasper", "mini_suckalot" -> 13;
            case "mini_jimmy" -> 16;
            default -> 14;
        };
        return parts.size() == expected ? model : null;
    }

    private static String look(List<BlockDisplay> parts) {
        Set<Material> all = new HashSet<>();
        parts.forEach(p -> all.add(p.getBlock().getMaterial()));
        Material first = parts.getFirst().getBlock().getMaterial();
        if (all.contains(Material.AMETHYST_BLOCK)) {
            return "mini_hollow";
        }
        if (all.contains(Material.LIME_WOOL)) {
            return switch (first) {
                case BLACK_WOOL -> "mini_shadow_black";
                case WHITE_WOOL -> "mini_shadow_white";
                case BROWN_WOOL -> "mini_shadow_brown";
                default -> "mini_shadow_light_gray";
            };
        }
        return switch (first) {
            case BLACK_CONCRETE -> "mini_suckalot";
            case GRAY_WOOL -> "mini_jasper";
            case BROWN_WOOL -> "mini_jimmy";
            default -> null;
        };
    }

    /** The model for everything a boss wears, or null for a boss this plugin has no model of. */
    static String bossBody(Entity boss, List<BlockDisplay> parts) {
        Set<Material> all = new HashSet<>();
        parts.forEach(p -> all.add(p.getBlock().getMaterial()));
        if (boss instanceof MagmaCube && all.equals(Set.of(Material.BLACK_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.GRAY_CONCRETE,
                Material.REDSTONE_BLOCK, Material.SHROOMLIGHT, Material.WHITE_WOOL)) && parts.size() == 17) {
            return "suckalot";
        }
        return boss instanceof WitherSkeleton && all.equals(Set.of(Material.GOLD_BLOCK, Material.AMETHYST_BLOCK, Material.CRYING_OBSIDIAN))
                && parts.size() == 17 ? "hollow_king" : null;
    }

    /** The shield model of the same size, or null. */
    static String shield(BlockDisplay d) {
        float w = d.getTransformation().getScale().x();
        float h = d.getTransformation().getScale().y();
        return near(w, 5.6f) && near(h, 5.3125f) ? "shield_shadow" : near(w, 6.46f) && near(h, 5.6875f) ? "shield_jasper"
                : near(w, 5.6f) && near(h, 4.375f) ? "shield_jimmy" : near(w, 8.16f) && near(h, 2.6f) ? "shield_suckalot"
                : near(w, 4.4f) && near(h, 7.8f) ? "shield_hollow" : null;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.005f;
    }
}
