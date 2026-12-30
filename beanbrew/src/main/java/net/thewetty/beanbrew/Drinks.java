package net.thewetty.beanbrew;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;

/** Makes and recognises the two drinks. Both are potions without effects, so every game can show and drink them. */
final class Drinks {

    static final int STACK = 16;

    enum Kind {
        BEER("can", Color.fromRGB(0xE8B23A), "beers"), JUICE("juice", Color.fromRGB(0xF5D36B), "juices");

        final String id;
        final Color color;
        /** Where a player's total is kept. */
        final NamespacedKey total;

        Kind(String id, Color color, String total) {
            this.id = id;
            this.color = color;
            this.total = new NamespacedKey("beanbrew", total);
        }
    }

    private static final NamespacedKey KEY = new NamespacedKey("beanbrew", "drink");

    private final BeanBrewPlugin plugin;

    Drinks(BeanBrewPlugin plugin) {
        this.plugin = plugin;
    }

    /** Which drink this is, or null for any other item. */
    static Kind kind(ItemStack item) {
        if (item == null || item.isEmpty() || item.getType() != Material.POTION) {
            return null;
        }
        String id = item.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        for (Kind k : Kind.values()) {
            if (k.id.equals(id)) {
                return k;
            }
        }
        return null;
    }

    ItemStack make(Kind kind, int amount) {
        ItemStack item = picture(kind, plugin.name(kind), kind == Kind.BEER ? "Ice cold. One is fine, a few is fun." : "Ice cold, with a straw.",
                "A small boost. They add up.");
        item.editPersistentDataContainer(data -> data.set(KEY, PersistentDataType.STRING, kind.id));
        item.setAmount(amount);
        return item;
    }

    /** Only looks like the drink. */
    static ItemStack picture(Kind kind, String name, String... lore) {
        ItemStack item = new ItemStack(Material.POTION);
        item.editMeta(PotionMeta.class, meta -> {
            meta.setColor(kind.color);
            meta.displayName(plain(name, kind == Kind.BEER ? NamedTextColor.AQUA : NamedTextColor.GREEN));
            meta.lore(List.of(lore).stream().map(l -> plain(l, NamedTextColor.GRAY)).toList());
        });
        item.setData(DataComponentTypes.MAX_STACK_SIZE, STACK);
        item.unsetData(DataComponentTypes.USE_REMAINDER); // No glass bottle comes back.
        item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addString("beanbrew_" + kind.id));
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hiddenComponents(Set.of(DataComponentTypes.POTION_CONTENTS)));
        return item;
    }

    static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }
}
