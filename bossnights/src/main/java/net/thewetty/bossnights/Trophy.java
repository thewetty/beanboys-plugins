package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

/** One keepsake for each fighter, with the date and who was there. */
final class Trophy {
    private Trophy() {}

    static String name(Kind kind) {
        return switch (kind) {
            case SHADOW -> "Your Missing Sock";
            case JASPER -> "Jasper's White Bib";
            case JIMMY -> "Jimmy's Treat Bag";
            case SUCKALOT -> "Golden Tennis Ball";
            case HOLLOW -> "Crown of the Hollow King";
            case BEANIS -> "BEANIS BOI Mirror";
            case MULLET -> "Hot Pink Fanny Pack";
            case GIGA -> "Blue";
            case HUSH -> "Expired Library Card";
            case WEEPINGTON -> "Madame Weepington's Top Hat";
            case CONDUCTOR -> "Stamped Midnight Ticket";
            case CLANK -> "The Spare Key";
        };
    }

    private static String note(Kind kind) {
        return switch (kind) {
            case SHADOW -> "Shadow had it all along. Slightly damp.";
            case JASPER -> "Spread it out and glide. Or don't.";
            case JIMMY -> "Smells of victory, and tuna.";
            case SUCKALOT -> "Rescued from Sir Suckalot. Shadow wants it back.";
            case HOLLOW -> "Heavier than it looks.";
            case BEANIS -> "Off his windscreen. Objects in it are sadder than they appear.";
            case MULLET -> "There is a smaller one inside.";
            case GIGA -> "It is blue.";
            case HUSH -> "Shhh.";
            case WEEPINGTON -> "Still a bit damp.";
            case CONDUCTOR -> "Valid for one journey. Nobody knows where.";
            case CLANK -> "Never more than three turns.";
        };
    }

    static ItemStack of(Kind kind, String date, String owner, List<String> heroes) {
        ItemStack s = new ItemStack(switch (kind) {
            case SHADOW -> Material.LEATHER_BOOTS;
            case JASPER -> Material.LEATHER_CHESTPLATE;
            case JIMMY -> Material.BUNDLE;
            case SUCKALOT -> Material.SLIME_BALL;
            case HOLLOW -> Material.GOLDEN_HELMET;
            case BEANIS -> Material.SPYGLASS;
            case MULLET -> Material.PINK_BUNDLE;
            case GIGA -> Material.BLUE_DYE;
            case HUSH -> Material.ECHO_SHARD;
            case WEEPINGTON -> Material.LEATHER_HELMET;
            case CONDUCTOR -> Material.PAPER;
            case CLANK -> Material.TRIAL_KEY;
        });
        s.editMeta(m -> {
            m.displayName(plain(name(kind), NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
            List<Component> lore = new ArrayList<>();
            lore.add(plain(note(kind), NamedTextColor.WHITE));
            lore.add(plain("Won by " + owner + ", " + date, NamedTextColor.LIGHT_PURPLE));
            if (heroes.size() > 1) {
                lore.add(plain("Fought alongside:", NamedTextColor.GRAY));
                heroes.stream().filter(h -> !h.equals(owner)).limit(10)
                        .forEach(h -> lore.add(plain("  " + h, NamedTextColor.GRAY)));
            }
            m.lore(lore);
            m.setEnchantmentGlintOverride(true);
            m.setMaxStackSize(1);
            if (m instanceof LeatherArmorMeta leather) {
                leather.setColor(kind == Kind.WEEPINGTON ? Color.fromRGB(25, 25, 25) : Color.WHITE);
            }
            if (m instanceof ArmorMeta armour) {
                armour.setUnbreakable(true);
                if (kind == Kind.HOLLOW) {
                    armour.setTrim(new ArmorTrim(TrimMaterial.AMETHYST, TrimPattern.SILENCE));
                }
            }
        });
        return s;
    }

    private static Component plain(String text, NamedTextColor colour) {
        return Component.text(text, colour).decoration(TextDecoration.ITALIC, false);
    }
}
