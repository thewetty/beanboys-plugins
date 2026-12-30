package net.thewetty.beanmenu;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.geysermc.cumulus.form.CustomForm;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.cumulus.util.FormImage;
import org.geysermc.geyser.api.GeyserApi;

/** Draws pages with Bedrock's own forms. Only touched when Geyser is installed. */
final class BedrockView {

    private BedrockView() {
    }

    static boolean isBedrock(UUID player) {
        return GeyserApi.api() != null && GeyserApi.api().isBedrockPlayer(player);
    }

    /** The answer is the button's place (the exit button comes last) and what was typed. It may come on any thread. */
    static void show(UUID player, Page page, BiConsumer<Integer, String> answer) {
        String text = String.join("\n", page.body().stream().map(BedrockView::plain).toList());
        if (page.input() != null) {
            CustomForm.Builder form = CustomForm.builder().title(plain(page.title()));
            if (!text.isEmpty()) {
                form.label(text);
            }
            form.input(page.input().label());
            form.validResultHandler(r -> answer.accept(0, r.asInput(text.isEmpty() ? 0 : 1)));
            GeyserApi.api().sendForm(player, form);
            return;
        }
        SimpleForm.Builder form = SimpleForm.builder().title(plain(page.title())).content(text.isEmpty() ? "" : text + "\n ");
        List<Page.Button> all = new ArrayList<>(page.buttons());
        all.add(page.exit());
        for (Page.Button b : all) {
            // The second line stands in for the tooltip, which Bedrock does not have.
            String label = b.label() + (b.tip().isEmpty() ? "" : "\n§8" + b.tip());
            if (b.icon() == null) {
                form.button(label);
            } else {
                form.button(label, FormImage.Type.PATH, "textures/" + (b.icon().bedrock().contains("/") ? "" : "items/") + b.icon().bedrock());
            }
        }
        form.validResultHandler(r -> answer.accept(r.clickedButtonId(), null));
        GeyserApi.api().sendForm(player, form);
    }

    private static String plain(Component c) {
        return LegacyComponentSerializer.legacySection().serialize(c);
    }
}
