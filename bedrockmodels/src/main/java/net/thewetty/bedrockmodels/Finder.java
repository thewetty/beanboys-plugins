package net.thewetty.bedrockmodels;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Recognises what the other plugins have built from displays, without those plugins knowing about this one. */
final class Finder {
    static final String BOSS = "bossnights_boss";
    static final String COMPANION = "bossnights_companion";
    /** The BeanBoy, who comes to help. */
    static final String HELPER = "bossnights_helper";

    /** The pairs players earn, from RareWings. */
    static final String RARE = "rare_";

    private Finder() {}

    static boolean isWings(String cosmetic) {
        return cosmetic.equals("wings") || cosmetic.startsWith(RARE);
    }

    /** The model name of a wing or backpack, or null. All four wing pieces are one model here. */
    static String cosmetic(ItemDisplay d) {
        ItemStack stack = d.getItemStack();
        ItemMeta meta = stack.isEmpty() ? null : stack.getItemMeta();
        if (meta == null || !meta.hasItemModel()) {
            return null;
        }
        NamespacedKey key = meta.getItemModel();
        if (key.getNamespace().equals("rarewings")) {
            return RARE + key.getKey().replaceFirst("_.*", "");
        }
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

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.005f;
    }
}
