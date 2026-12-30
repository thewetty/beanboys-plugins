package net.thewetty.beanmenu;

import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;

/** One screen, the same for Java and Bedrock. With an input, the answer goes to the first button. */
record Page(Component title, Section.Icon icon, List<Component> body, Input input, List<Button> buttons, Button exit, int columns) {

    record Input(String label, int maxLength) {
    }

    /** The action gets what was typed, or null when the page has no input. */
    record Button(String label, Section.Icon icon, PlayerHeadObjectContents.SkinSource head, String tip, Consumer<String> action) {
        Button(String label, Section.Icon icon, String tip, Runnable action) {
            this(label, icon, null, tip, typed -> action.run());
        }
    }
}
