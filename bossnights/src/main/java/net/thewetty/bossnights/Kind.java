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
            List.of(Attack.STEP, Attack.ZOOMIES), List.of(Attack.RAIN),
            Map.of(Attack.STEP, "Pounce! Get out of the ring!", Attack.ZOOMIES, "He's fast! Get out of his way!",
                    Attack.RAIN, "It's raining treats! Keep moving!", Attack.DECOYS, "Too many Jimmys! Find the real one!"),
            Material.COOKIE, Particle.CRIT, Sound.ENTITY_CAT_HISS, 0.7f,
            "Stolen Treat", "Take back the treats!",
            "Do check your pockets. Jimothy is about.",
            "He has stolen the treats. All of them. Fetch them back, would you?",
            "Jimothy surrenders. He would like it noted that he was winning.",
            "Jimothy has made off with the treats. Dreadful."),
    SUCKALOT("Sir Suckalot", "He stole Shadow's tennis balls", TextColor.color(0xFF4B4B),
            4, 2.08, 2.08, 2.4, 0.2,
            List.of(Attack.ZOOMIES, Attack.LASERS), List.of(Attack.RAIN),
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
            "The Hollow King sinks back into the ground."),
    BEANIS("THE BEANIS BOY", "He has been driving for a very long time", TextColor.color(0xE8D3A2),
            3, 5.6, 1.512, 1.9, 0.24,
            List.of(Attack.SPIN, Attack.GAS, Attack.SLAM), List.of(Attack.RAIN, Attack.ZOOMIES),
            Map.of(Attack.SPIN, "He's doing donuts! Stand back!", Attack.GAS, "Exhaust fumes! Get out of the cloud!",
                    Attack.SLAM, "HONK! Jump over the ring!", Attack.RAIN, "It's raining beans! Keep moving!",
                    Attack.ZOOMIES, "He's flooring it! Get out of his way!"),
            Material.COCOA_BEANS, Particle.CLOUD, Sound.ENTITY_GOAT_SCREAMING_LONG_JUMP, 0.5f,
            "Hot Peanut", "Squash the hot peanuts!",
            "A car is coming. The driver looks sad. It is THE BEANIS BOY, and he is not going to brake.",
            "He has opened a bag of hot peanuts. They are relatives. Squash them, please.",
            "He has run out of petrol, but not out of tears. Somebody give the poor bean a hug.",
            "THE BEANIS BOY has driven off into the sunset. He didn't wave."),
    MULLET("The Mullet", "The party never stopped. Nobody told him", TextColor.color(0xF04FB0),
            1.8, 5.0, 4.86, 1.26, 0.24,
            List.of(Attack.SLAM, Attack.FLASH, Attack.RAIN), List.of(Attack.SPIN, Attack.STEP),
            Map.of(Attack.SLAM, "Bass drop! Jump over it!", Attack.FLASH, "Sunglasses flash! LOOK AWAY!",
                    Attack.RAIN, "He's emptying the fanny pack! Keep moving!", Attack.SPIN, "Dance floor! Stand back!",
                    Attack.STEP, "Stage dive! Get out of the ring!"),
            Material.MUSIC_DISC_CAT, Particle.NOTE, Sound.BLOCK_NOTE_BLOCK_BIT, 0.7f,
            "Back-up Dancer", "Clear the dance floor!",
            "I can hear a boombox. I can also see a mullet. Do stretch before you begin.",
            "His back-up dancers are keeping the party going. Do show them the exit.",
            "What a night. He says you are welcome at the next one. Bring snacks.",
            "The party has moved on. He left the boombox running."),
    GIGA("Giga Blue", "He is just Giga Blue", TextColor.color(0x3D6BFF),
            2.3, 6.21, 6.21, 1.7, 0.12,
            List.of(Attack.NECK, Attack.SLAM), List.of(Attack.RAIN, Attack.NECK),
            Map.of(Attack.NECK, "His neck is stretching! Get out of the ring!", Attack.SLAM, "Headbutt! Jump over the ring!",
                    Attack.RAIN, "It's raining blue! Keep moving!"),
            Material.LAPIS_LAZULI, Particle.FALLING_WATER, Sound.BLOCK_BEACON_AMBIENT, 0.5f,
            "Bit of Blue", "Get rid of the bits of blue!",
            "He is blue. He is very large. I have no further information.",
            "Smaller blue ones. I don't know either.",
            "He is lying down now. Still blue.",
            "He has stopped staring. Nobody knows why he started."),
    HUSH("Old Hush", "He can't see you. He can hear you", TextColor.color(0x2FB7B0),
            1.6, 4.64, 4.64, 1.0, 0.17,
            List.of(Attack.SLAM, Attack.BEAM), List.of(Attack.ORBS),
            Map.of(Attack.SLAM, "Stomp! Jump over the ring!", Attack.BEAM, "He's going to shout! Step aside!",
                    Attack.ORBS, "Dodge the echoes!"),
            Material.ECHO_SHARD, Particle.SCULK_SOUL, Sound.ENTITY_WARDEN_AMBIENT, 0.8f,
            "Whisper", "Silence the whispers!",
            "Lower your voices, please. Old Hush is a librarian, and somebody has woken him.",
            "Those whispers are helping him hear. Do quieten them.",
            "Peace and quiet at last. All books are now one week overdue.",
            "Old Hush has gone back to his shelves. On tiptoe."),
    WEEPINGTON("Madame Weepington", "Three hundred years of stage tears", TextColor.color(0xE9DDF2),
            1.25, 5.0, 5.08, 2.5, 0.2,
            List.of(Attack.RAIN, Attack.ORBS), List.of(Attack.BEAM),
            Map.of(Attack.RAIN, "She's crying! Keep out of the tears!", Attack.ORBS, "Dodge the tears!",
                    Attack.BEAM, "The high note! Step aside!"),
            Material.GHAST_TEAR, Particle.SPLASH, Sound.ENTITY_GHAST_WARN, 0.7f,
            "Understudy", "Boo the understudies!",
            "Madame Weepington, star of the opera. She will be crying this evening, and so may you.",
            "Her understudies are holding the curtain up. Do see them off.",
            "Bravo! She has left the stage. There will be no encore.",
            "Madame Weepington has flounced off in tears."),
    CONDUCTOR("The Midnight Conductor", "Tickets, please", TextColor.color(0x5B8DEF),
            1.7, 4.08, 4.08, 1.0, 0.23,
            List.of(Attack.TRAIN, Attack.ORBS), List.of(Attack.STEP),
            Map.of(Attack.TRAIN, "Train coming! Get off the track!", Attack.ORBS, "Dodge the fines!",
                    Attack.STEP, "All change! Get out of the ring!"),
            Material.PAPER, Particle.CAMPFIRE_COSY_SMOKE, Sound.BLOCK_BELL_USE, 0.6f,
            "Stowaway", "Throw out the stowaways!",
            "The midnight train is running late. The Conductor is blaming the passengers. That is you.",
            "He has stowaways on board. Put them off at the next stop, would you?",
            "End of the line. Please take all your belongings with you.",
            "The midnight train has departed. Without you."),
    CLANK("Clank", "Somebody wound him up", TextColor.color(0xD9B45B),
            1.7, 4.59, 4.59, 1.6, 0.2,
            List.of(Attack.SLAM, Attack.SPIN, Attack.ZOOMIES), List.of(Attack.RAIN),
            Map.of(Attack.SLAM, "Jump over the shockwave!", Attack.SPIN, "He's spinning! Stand back!",
                    Attack.ZOOMIES, "He's charging! Get out of his way!", Attack.RAIN, "Loose bolts! Keep moving!"),
            Material.IRON_NUGGET, Particle.ELECTRIC_SPARK, Sound.ENTITY_IRON_GOLEM_REPAIR, 0.6f,
            "Mini Clank", "Switch off the Mini Clanks!",
            "Clank is an earlier model of butler. I would not call us related.",
            "He has built little ones. They have little keys. Do see to them.",
            "He has run down. I shall put the key somewhere safe. Again.",
            "Clank has marched off into the distance. He never did learn to turn quickly.");

    enum Attack { SLAM, ORBS, STEP, GUARDS, RAIN, ZOOMIES, GAS, DECOYS, SUCTION, LASERS, BEAM, SPIN, TRAIN, FLASH, NECK }

    /** The name everyone sees. The server can choose another one in config.yml. */
    String title;
    private final String ownTitle;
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
        this.ownTitle = title;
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

    /** Stays up in the air until she is brought down. */
    boolean flies() {
        return this == WEEPINGTON;
    }

    String he() {
        return this == WEEPINGTON ? "She" : "He";
    }

    /** Still work with /bossnight start, but the ten on the bill are the others. */
    boolean spare() {
        return this == HUSH || this == WEEPINGTON;
    }

    static List<Kind> bill() {
        return Arrays.stream(values()).filter(k -> !k.spare()).toList();
    }

    static void rename(org.bukkit.configuration.file.FileConfiguration config) {
        for (Kind k : values()) {
            String name = config.getString("names." + k.id(), "");
            k.title = name == null || name.isBlank() ? k.ownTitle : name.strip();
        }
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
        return bill().stream().map(Kind::id).toList();
    }
}
