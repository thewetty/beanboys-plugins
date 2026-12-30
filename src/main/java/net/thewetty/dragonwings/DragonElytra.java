package net.thewetty.dragonwings;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.key.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

/**
 * Gives the elytra on a wearer's back the dragon look, the way a cape does.
 *
 * Only the item's worn appearance changes. Flight, durability, enchantments and
 * its name stay as they are, and the normal look returns when it is taken off.
 */
final class DragonElytra {
    static final Key LOOK = Key.key("dragonwings", "dragon_elytra");
    /** Marks a changed elytra and remembers its own look, if it had a custom one. */
    private static final NamespacedKey MARK = new NamespacedKey("dragonwings", "original_look");
    private static final String DEFAULT = "default";
    private static final String NONE = "none";

    private DragonElytra() {}

    static boolean isElytra(ItemStack stack) {
        return stack != null && stack.getType() == Material.ELYTRA;
    }

    private static boolean isMarked(ItemStack stack) {
        return isElytra(stack) && stack.getPersistentDataContainer().has(MARK);
    }

    /** Dresses the worn elytra and undresses any that has been moved elsewhere. */
    static void refresh(Player p, boolean wearer) {
        PlayerInventory inv = p.getInventory();
        ItemStack chest = inv.getChestplate();
        if (wearer && isElytra(chest)) {
            dress(chest);
        }
        ItemStack[] all = inv.getContents();
        int chestSlot = 38;
        for (int i = 0; i < all.length; i++) {
            if (!(wearer && i == chestSlot)) {
                restore(all[i]);
            }
        }
        ItemStack cursor = p.getItemOnCursor();
        if (restore(cursor)) {
            p.setItemOnCursor(cursor);
        }
    }

    static void restoreAll(Player p) {
        refresh(p, false);
    }

    private static void dress(ItemStack stack) {
        if (isMarked(stack)) {
            return;
        }
        Equippable now = stack.getData(DataComponentTypes.EQUIPPABLE);
        if (now == null) {
            return;
        }
        String original = !stack.isDataOverridden(DataComponentTypes.EQUIPPABLE) ? DEFAULT
                : now.assetId() == null ? NONE : now.assetId().asString();
        stack.editPersistentDataContainer(pdc -> pdc.set(MARK, PersistentDataType.STRING, original));
        stack.setData(DataComponentTypes.EQUIPPABLE, now.toBuilder().assetId(LOOK).build());
    }

    /** @return true if the item was a dressed elytra and has been changed back */
    static boolean restore(ItemStack stack) {
        if (!isMarked(stack)) {
            return false;
        }
        String original = stack.getPersistentDataContainer().get(MARK, PersistentDataType.STRING);
        stack.editPersistentDataContainer(pdc -> pdc.remove(MARK));
        Equippable now = stack.getData(DataComponentTypes.EQUIPPABLE);
        if (DEFAULT.equals(original) || original == null || now == null) {
            stack.resetData(DataComponentTypes.EQUIPPABLE);
        } else {
            stack.setData(DataComponentTypes.EQUIPPABLE, now.toBuilder()
                    .assetId(NONE.equals(original) ? null : Key.key(original)).build());
        }
        return true;
    }
}
