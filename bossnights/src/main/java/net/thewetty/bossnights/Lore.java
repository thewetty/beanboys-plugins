package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/** Rupert's notes on every boss: who they are, and how to beat them. Read with /bosslore. */
final class Lore implements TabExecutor {
    /** The rule of the puzzle, short enough for the line above the hotbar. */
    static String tip(Kind kind) {
        return switch (kind) {
            case SHADOW -> "Hit the glowing ball far away from him. He can't resist!";
            case JASPER -> "Stand under the falling glasses and catch them!";
            case JIMMY -> "Too many Jimmys! The real one drops crumbs!";
            case SUCKALOT -> "Don't squash the dust bunnies! Lead them into his mouth!";
            case HOLLOW -> "The dark is coming! Stand in the light!";
            case BEANIS -> "Stop that car! Get a haystack between you and him!";
            case MULLET -> "Do the moves he calls!";
            case GIGA -> "Hide from his stare! Get behind a rock!";
            case HUSH -> "He's about to listen. Sneak or stand still!";
            case WEEPINGTON -> "Hit her fireballs back at her!";
            case CONDUCTOR -> "Get to the platform he calls!";
            case CLANK -> "Get behind him and hit the key!";
        };
    }

    private static String[] pages(Kind kind) {
        return switch (kind) {
            case SHADOW -> new String[] {
                "A very good boy. He guards the house, the sofa and above all the tennis balls. Something in the woods made him grow, and nobody has told him.",
                "He means no harm. He simply doesn't know how big his paws are. As for the smell: my sensors have a file on it. It is a long file.",
                "A tennis ball starts to glow. Hit it, and it flies the way you are looking. If it lands far enough from him, he runs after it and lies down to chew. That is your moment."};
            case JASPER -> new String[] {
                "Grey, with a spotless white bib. By day he sleeps. At three in the morning he remembers every wrong ever done to him.",
                "No glass is safe near Master Jasper. He looks you in the eye, and then he pushes it off the table. Slowly.",
                "Glasses fall into the green rings. Someone must stand under each one to catch it. Other times he turns into a loaf. Then nothing hurts him, so pet him awake. Either way, he forgets to fight."};
            case JIMMY -> new String[] {
                "Small, stripy and never hungry, because he has already eaten yours. When he is in trouble he is called Jimothy. He is often called Jimothy.",
                "I have counted the treats every evening. The number has never once gone up.",
                "He hides among copies of himself. Only the real one drops cookie crumbs. Look at the ground before you swing: the copies scratch."};
            case SUCKALOT -> new String[] {
                "He used to be the only machine in the house. Then I arrived. He has not taken it well.",
                "He stole Master Shadow's tennis balls to get attention. It worked. He has our attention.",
                "Dust bunnies come out before he starts sucking. Leave them alive! They follow you, so stand near his mouth and let him swallow them. Two or three and he is jammed."};
            case HOLLOW -> new String[] {
                "Nobody remembers which country he was king of. He doesn't either. He remembers only the crown.",
                "His acolytes tell him he is still loved. It is a kind lie, and it keeps his shield up.",
                "He puts out the sky. One pillar of light is left. Get into it before the dark falls, all of you, and the light turns on him."};
            case BEANIS -> new String[] {
                "He drives an old car down an empty highway. Nobody knows where to. He hasn't smiled since the day he set off.",
                "He looks like a peanut, and a peanut is strictly speaking a bean. He will explain this to you for four hours. His cheerful cousin, The BeanBoy, sends him postcards. He keeps them in the glovebox.",
                "Nobody can stop his car on foot. Three haystacks appear. Stand so that one is between you and him, and let him drive at you. When he crashes into the hay, that is your moment."};
            case MULLET -> new String[] {
                "Business in the front, party in the back. He came for one song in 1989 and the song is still going. Everybody likes him. It is impossible not to.",
                "The fanny pack holds cassettes, snacks, a spare headband and a second fanny pack. The sunglasses stay on at night. I asked why. He pointed at me with both hands.",
                "He calls three dance moves. JUMP, CROUCH, SPIN right round, or FREEZE. Get at least two of the three right and he stops to clap for you. That is your moment."};
            case GIGA -> new String[] {
                "Giga Blue.",
                "He does not speak. He looks at things. I have searched every file I own, and they all say the same: he's just Giga Blue.",
                "His neck goes up and he stares. Three rocks appear: get one between you and him before the stare lands. Later he walks round and stares again, so go round your rock. If he sees nobody, his head comes down."};
            case HUSH -> new String[] {
                "Long ago there was a library under the mountain. Old Hush looked after it. Then somebody opened a bag of crisps.",
                "He lost his sight among the small print, but he hears a page turn from forty paces. The library has been very quiet since. So have its visitors.",
                "First comes a deep hum, then he listens. Sneak or stand still, and don't hit him. If he hears nobody, he gets confused and drops his guard."};
            case WEEPINGTON -> new String[] {
                "She sang the lead in every opera of the Nether for three hundred years. One critic called her last show 'a bit damp'.",
                "She has cried ever since, in tune. The critic has not been found.",
                "She floats out of reach and throws fireballs. Hit them back at her. Two or more in a row and she drops to the ground. Bows can reach her in the air, but only just."};
            case CONDUCTOR -> new String[] {
                "There is a railway above the Nether, and it runs on time. There is also a train that isn't in the timetable. It comes at midnight, and he is the one who drives it.",
                "He has never had a passenger with a valid ticket. He is still hoping.",
                "Three platforms appear: red, yellow and blue. He calls one, so be on it when the train comes. Later he may call one that is closed. Then use either of the others."};
            case CLANK -> new String[] {
                "He was built to serve tea. Someone wound the key one turn too many, and he has been serving it ever since. With force.",
                "He carries my old serial number. I would rather not talk about it.",
                "His front is solid iron. He turns slowly, so let one friend keep him busy while the others go round and hit the golden key on his back. After enough hits he runs down."};
        };
    }

    static Component invitation(Kind kind) {
        return Component.text("Read Rupert's notes on " + kind.title + ": ", NamedTextColor.GRAY)
                .append(Component.text("/bosslore " + kind.id(), NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.runCommand("/bosslore " + kind.id())));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Kind kind = args.length == 0 ? null : Kind.of(args[0]);
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text(kind == null ? "Bosses: " + String.join(", ", Kind.ids()) : String.join(" ", pages(kind))));
            return true;
        }
        List<Component> pages = new ArrayList<>();
        if (kind == null) {
            Component list = Component.text("Rupert's notes\n\n", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD);
            for (Kind k : Kind.bill()) {
                list = list.append(Component.text(k.title + "\n", NamedTextColor.BLACK).decoration(TextDecoration.BOLD, false)
                        .clickEvent(ClickEvent.runCommand("/bosslore " + k.id())));
            }
            pages.add(list);
        } else {
            String[] text = pages(kind);
            for (int i = 0; i < text.length; i++) {
                pages.add(Component.text((i == text.length - 1 ? "How to beat " + (kind.flies() ? "her" : "him") : kind.title) + "\n\n",
                        NamedTextColor.DARK_PURPLE, TextDecoration.BOLD)
                        .append(Component.text(text[i], NamedTextColor.BLACK).decoration(TextDecoration.BOLD, false)));
            }
        }
        p.openBook(Book.book(Component.text("Boss notes"), Component.text("Rupert"), pages));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length != 1 ? List.of()
                : Kind.ids().stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
