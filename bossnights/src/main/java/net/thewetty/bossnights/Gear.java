package net.thewetty.bossnights;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

/** What the mobs wear, and the trophy. */
final class Gear {
    private Gear() {}

    static void dressKing(LivingEntity e) {
        EntityEquipment q = e.getEquipment();
        q.setHelmet(king(Material.NETHERITE_HELMET));
        q.setChestplate(king(Material.NETHERITE_CHESTPLATE));
        q.setLeggings(king(Material.NETHERITE_LEGGINGS));
        q.setBoots(king(Material.NETHERITE_BOOTS));
        ItemStack sword = looksOnly(Material.NETHERITE_SWORD);
        sword.editMeta(m -> m.setEnchantmentGlintOverride(true));
        q.setItemInMainHand(sword);
        noDrops(q);
    }

    private static ItemStack king(Material piece) {
        ItemStack s = looksOnly(piece);
        s.editMeta(ArmorMeta.class, m -> m.setTrim(new ArmorTrim(TrimMaterial.GOLD, TrimPattern.SILENCE)));
        return s;
    }

    /** Armour for show. The boss's toughness comes from his health alone. */
    private static ItemStack looksOnly(Material material) {
        ItemStack s = new ItemStack(material);
        s.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
        return s;
    }

    static void dressConductor(LivingEntity e) {
        EntityEquipment q = e.getEquipment();
        q.clear();
        q.setChestplate(robe(Material.LEATHER_CHESTPLATE, Color.fromRGB(30, 50, 120)));
        q.setLeggings(robe(Material.LEATHER_LEGGINGS, Color.fromRGB(25, 30, 60)));
        q.setBoots(robe(Material.LEATHER_BOOTS, Color.fromRGB(20, 20, 20)));
        q.setItemInMainHand(new ItemStack(Material.LANTERN));
        noDrops(q);
    }

    static void dressGuard(LivingEntity e) {
        EntityEquipment q = e.getEquipment();
        q.clear();
        q.setItemInMainHand(looksOnly(Material.STONE_SWORD));
        q.setChestplate(robe(Material.LEATHER_CHESTPLATE, Color.fromRGB(60, 40, 80)));
        noDrops(q);
    }

    static void dressAcolyte(LivingEntity e, Kind kind) {
        Color robe = kind == Kind.MULLET ? Color.fromRGB(240, 60, 170) : kind == Kind.HOLLOW ? Color.fromRGB(110, 40, 160) : Color.fromRGB(120, 90, 50);
        EntityEquipment q = e.getEquipment();
        q.clear();
        q.setHelmet(robe(Material.LEATHER_HELMET, robe));
        q.setChestplate(robe(Material.LEATHER_CHESTPLATE, kind == Kind.MULLET ? Color.fromRGB(20, 170, 170) : robe));
        q.setLeggings(robe(Material.LEATHER_LEGGINGS, kind == Kind.MULLET ? Color.fromRGB(110, 40, 190) : kind == Kind.HOLLOW ? Color.fromRGB(70, 25, 105) : Color.fromRGB(60, 50, 40)));
        q.setItemInMainHand(new ItemStack(kind == Kind.MULLET ? Material.JUKEBOX : kind == Kind.HOLLOW ? Material.SOUL_LANTERN : Material.CHEST));
        noDrops(q);
    }

    private static ItemStack robe(Material piece, Color colour) {
        ItemStack s = looksOnly(piece);
        s.editMeta(LeatherArmorMeta.class, m -> m.setColor(colour));
        return s;
    }

    private static void noDrops(EntityEquipment q) {
        q.setHelmetDropChance(0);
        q.setChestplateDropChance(0);
        q.setLeggingsDropChance(0);
        q.setBootsDropChance(0);
        q.setItemInMainHandDropChance(0);
        q.setItemInOffHandDropChance(0);
    }

}
