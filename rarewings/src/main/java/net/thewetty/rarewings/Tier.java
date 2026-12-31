package net.thewetty.rarewings;

import java.util.Arrays;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;

/** The pairs, in the order they are earned. The names are also the names of the models in the resource pack. */
enum Tier {
    DRAGON("Dragon Wings", 0xB9A6C9, 0.65f, null, null),
    AMETHYST("Amethyst Wings", 0xC77DFF, 0.67f, Color.fromRGB(0xD680FF), Color.fromRGB(0x5A1E9C)),
    VOID("Void Wings", 0xFF5CF6, 0.71f, Color.fromRGB(0xFF5CF6), Color.fromRGB(0x3A0068)),
    STARFALL("Starfall Wings", 0x9FE8FF, 0.75f, Color.fromRGB(0xBEFAFF), Color.fromRGB(0x7A3CFF));

    final String title;
    final TextColor colour;
    final float scale;
    /** The trail fades from the first colour to the second. */
    final Color bright;
    final Color dark;

    Tier(String title, int colour, float scale, Color bright, Color dark) {
        this.title = title;
        this.colour = TextColor.color(colour);
        this.scale = scale;
        this.bright = bright;
        this.dark = dark;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    Component label() {
        return Component.text(title, colour, TextDecoration.BOLD);
    }

    static Component plain(String text) {
        return Component.text(text, NamedTextColor.GRAY);
    }

    static Tier of(String id) {
        return Arrays.stream(values()).filter(t -> t.id().equalsIgnoreCase(id)).findFirst().orElse(null);
    }
}
