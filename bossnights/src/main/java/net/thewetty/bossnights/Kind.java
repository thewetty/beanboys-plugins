package net.thewetty.bossnights;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;

/** Every boss: how he looks, moves, fights and talks. Pets are never killed, only tired out. */
enum Kind {
    SHADOW("Giant Shadow", "He's a good boy. A very, very big good boy", TextColor.color(0xFFB347),
            5.0, 4.25, 4.09, 1.6, 0.25,
            List.of(Attack.SLAM, Attack.ORBS, Attack.ZOOMIES, Attack.GAS), List.of(Attack.ZOOMIES),
            Map.of(Attack.SLAM, "WOOF! Jump over the bark!", Attack.ORBS, "Dodge the tennis balls!",
                    Attack.ZOOMIES, "Zoomies! Get out of his way!", Attack.GAS, "Oh no. Get out of the cloud!"),
            Material.SLIME_BALL, Particle.WAX_ON, Sound.ENTITY_WOLF_AMBIENT, 0.5f,
            "Tennis Ball", "Take his tennis balls!",
            "Do be careful. Master Shadow has the zoomies, and he appears to have grown.",
            "He is guarding his tennis balls. Do relieve him of them.",
            "Splendid. He's all tired out. Who's a good boy, then?",
            "Master Shadow got bored and wandered off."),
    JASPER("Giant Jasper", "It is 3 a.m. and he has chosen you", TextColor.color(0xB8C4D6),
            6.5, 4.55, 3.33, 1.9, 0.16,
            List.of(Attack.SLAM, Attack.RAIN, Attack.ZOOMIES), List.of(Attack.STEP),
            Map.of(Attack.SLAM, "Belly flop! Jump over it!", Attack.RAIN, "He's knocking the drinks off. Keep moving!",
                    Attack.ZOOMIES, "3 a.m. zoomies! Get out of his way!", Attack.STEP, "He's jumping off the counter! Get out of the ring!"),
            Material.GLASS_BOTTLE, Particle.SPLASH, Sound.ENTITY_CAT_AMBIENT, 0.5f,
            "Red Dot", "Catch the red dots!",
            "It is three in the morning, and Master Jasper would like a word.",
            "He has seen the red dot. Do catch it before he does.",
            "Magnificent. Master Jasper requires a nap. Another nap.",
            "Master Jasper has lost interest. In all of you."),
    JIMMY("Giant Jimmy", "Jimothy, to those who fear him", TextColor.color(0xE8A15C),
            5.0, 3.5, 2.56, 1.5, 0.31,
            List.of(Attack.STEP, Attack.ZOOMIES, Attack.DECOYS), List.of(Attack.DECOYS),
            Map.of(Attack.STEP, "Pounce! Get out of the ring!", Attack.ZOOMIES, "He's fast! Get out of his way!",
                    Attack.DECOYS, "Too many Jimmys! Find the real one!"),
            Material.COOKIE, Particle.CRIT, Sound.ENTITY_CAT_HISS, 0.7f,
            "Stolen Treat", "Take back the treats!",
            "Do check your pockets. Jimothy is about.",
            "He has stolen the treats. All of them. Fetch them back, would you?",
            "Jimothy surrenders. He would like it noted that he was winning.",
            "Jimothy has made off with the treats. Dreadful."),
    SUCKALOT("Sir Suckalot", "He stole Shadow's tennis balls", TextColor.color(0xFF4B4B),
            4, 2.08, 2.08, 2.4, 0.2,
            List.of(Attack.SUCTION, Attack.ZOOMIES, Attack.GUARDS, Attack.LASERS), List.of(Attack.RAIN),
            Map.of(Attack.SUCTION, "He's sucking you in! Run!", Attack.ZOOMIES, "He's charging! Get out of his way!",
                    Attack.GUARDS, "Dust bunnies!", Attack.LASERS, "Laser eyes! Jump over the beams!",
                    Attack.RAIN, "Keep moving!"),
            Material.GRAY_DYE, Particle.LARGE_SMOKE, Sound.BLOCK_PISTON_EXTEND, 0.5f,
            "Stolen Tennis Ball", "Rescue the tennis balls!",
            "Sir Suckalot. That jealous, overbuilt carpet sweeper. He has Master Shadow's tennis balls.",
            "The stolen tennis balls are powering his shield. Rescue them!",
            "Cleaned up. Master Shadow will be wanting his tennis balls back.",
            "Sir Suckalot has returned to his charger. Smugly."),
    HOLLOW("The Hollow King", "Bring him down together", TextColor.color(0xFF55FF),
            2.6, 6.24, 6.24, 1.3, 0,
            List.of(Attack.SLAM, Attack.ORBS, Attack.STEP), List.of(Attack.GUARDS, Attack.RAIN),
            Map.of(Attack.SLAM, "Jump over the shockwave!", Attack.ORBS, "Dodge the souls!",
                    Attack.STEP, "Get out of the ring of fire!", Attack.GUARDS, "Hollow guards!", Attack.RAIN, "Keep moving!"),
            null, Particle.SOUL_FIRE_FLAME, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.8f,
            "Acolyte", "Defeat the acolytes!",
            "A gentleman in a crown is here. He does not appear to be expected.",
            "Those robed fellows are feeding his shield. Do see to them.",
            "The Hollow King has left the building. Permanently.",
            "The Hollow King sinks back into the ground.");

    enum Attack { SLAM, ORBS, STEP, GUARDS, RAIN, ZOOMIES, GAS, DECOYS, SUCTION, LASERS }

    final String title;
    final String subtitle;
    final TextColor colour;
    /** Size attribute, or the slime size for Sir Suckalot. */
    final double scale;
    final double height;
    /** Where riders sit, measured up from his feet. */
    final double seat;
    final double halfWidth;
    /** Blocks per tick. 0 leaves walking and hitting to the game's own mob. */
    final double speed;
    final List<Attack> attacks;
    /** Joins the others after the first shield. */
    final List<Attack> laterAttacks;
    final Map<Attack, String> hints;
    final Material thrown;
    final Particle trail;
    final Sound voice;
    final float voicePitch;
    final String keeper;
    final String keeperTitle;
    final String intro;
    final String shieldLine;
    final String winLine;
    final String giveUpLine;

    Kind(String title, String subtitle, TextColor colour, double scale, double height, double seat, double halfWidth,
            double speed, List<Attack> attacks, List<Attack> laterAttacks, Map<Attack, String> hints, Material thrown,
            Particle trail, Sound voice, float voicePitch, String keeper, String keeperTitle, String intro,
            String shieldLine, String winLine, String giveUpLine) {
        this.title = title;
        this.subtitle = subtitle;
        this.colour = colour;
        this.scale = scale;
        this.height = height;
        this.seat = seat;
        this.halfWidth = halfWidth;
        this.speed = speed;
        this.attacks = attacks;
        this.laterAttacks = laterAttacks;
        this.hints = hints;
        this.thrown = thrown;
        this.trail = trail;
        this.voice = voice;
        this.voicePitch = voicePitch;
        this.keeper = keeper;
        this.keeperTitle = keeperTitle;
        this.intro = intro;
        this.shieldLine = shieldLine;
        this.winLine = winLine;
        this.giveUpLine = giveUpLine;
    }

    boolean pet() {
        return this == SHADOW || this == JASPER || this == JIMMY;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Kind of(String id) {
        return Arrays.stream(values()).filter(k -> k.id().equalsIgnoreCase(id)).findFirst().orElse(null);
    }

    static List<String> ids() {
        return Arrays.stream(values()).map(Kind::id).toList();
    }
}
