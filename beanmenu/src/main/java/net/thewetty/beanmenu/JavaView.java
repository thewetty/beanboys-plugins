package net.thewetty.beanmenu;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;

/** Draws pages with the game's own dialog screens. */
final class JavaView {

    static final String SPACE = "beanmenu";
    private static final Key ITEMS = Key.key("minecraft:items");
    private static final int WIDTH = 340;

    private JavaView() {
    }

    static Dialog dialog(Page page, int number, boolean icons) {
        List<ActionButton> buttons = new ArrayList<>();
        int wide = width(page.columns());
        for (int i = 0; i < page.buttons().size(); i++) {
            buttons.add(button(page.buttons().get(i), "b/" + number + "/" + i, wide, icons));
        }
        ActionButton exit = button(page.exit(), "b/" + number + "/" + page.buttons().size(), 152, icons);
        List<DialogBody> body = new ArrayList<>();
        ItemStack item = icons && page.icon() != null ? item(page.icon()) : null;
        if (item != null) {
            body.add(DialogBody.item(item, null, false, false, 16, 16));
        }
        if (!page.body().isEmpty()) {
            body.add(DialogBody.plainMessage(Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), page.body().stream().map(JavaView::brighter).toList()), WIDTH));
        }
        List<DialogInput> inputs = page.input() == null ? List.of()
                : List.of(DialogInput.text("typed", Component.text(page.input().label())).width(200).maxLength(page.input().maxLength()).build());
        DialogBase base = DialogBase.builder(page.title()).canCloseWithEscape(true).pause(false)
                .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE).body(body).inputs(inputs).build();
        return Dialog.create(f -> f.empty().base(base).type(buttons.isEmpty() ? DialogType.notice(exit)
                : DialogType.multiAction(buttons, exit, page.columns())));
    }

    static int width(int columns) {
        return columns == 1 ? 200 : columns == 2 ? 152 : 112;
    }

    /** Long lists get a third column, so that they fit on the screen without scrolling. */
    static int columns(int buttons) {
        return buttons > 10 ? 3 : 2;
    }

    /** Chat's greys are hard to read here, because the world shows through behind the text. */
    private static Component brighter(Component c) {
        TextColor to = NamedTextColor.GRAY.equals(c.color()) ? TextColor.color(0xDADADA)
                : NamedTextColor.DARK_GRAY.equals(c.color()) ? TextColor.color(0xA8A8A8) : c.color();
        return c.color(to).children(c.children().stream().map(JavaView::brighter).toList());
    }

    static ActionButton button(Page.Button b, String click, int width, boolean icons) {
        return ActionButton.builder(label(b.label(), b.icon(), b.head(), icons)).width(width)
                .tooltip(b.tip().isEmpty() ? null : Component.text(b.tip(), NamedTextColor.GRAY))
                .action(DialogAction.customClick(Key.key(SPACE, click), null)).build();
    }

    static Component label(String text, Section.Icon icon, PlayerHeadObjectContents.SkinSource head, boolean icons) {
        Component c = Component.text(text);
        if (!icons || (icon == null && head == null)) {
            return c;
        }
        ObjectContents picture = head != null ? ObjectContents.playerHead(head) : ObjectContents.sprite(ITEMS, Key.key("item/" + icon.java()));
        return Component.object(picture).append(Component.text("  ")).append(c);
    }

    private static ItemStack item(Section.Icon icon) {
        Material m = Material.matchMaterial(icon.java().replaceFirst("_\\d+$", "").toUpperCase(Locale.ROOT));
        ItemType type = m == null ? null : m.asItemType();
        return type == null ? null : type.createItemStack();
    }
}
