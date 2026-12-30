package net.thewetty.beanmenu;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.event.RegistryEvents;
import io.papermc.paper.registry.keys.tags.DialogTagKeys;
import io.papermc.paper.registry.tag.TagKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Puts the menu on the game's quick actions key (G) and on the pause screen. The game only takes those while the
 * server starts, and they are the same for everyone, so this one has no numbers in it: its buttons lead to the live pages.
 */
public final class MenuBootstrap implements PluginBootstrap {

    @Override
    public void bootstrap(BootstrapContext context) {
        TypedKey<Dialog> key = TypedKey.create(RegistryKey.DIALOG, Key.key(JavaView.SPACE, "menu"));
        Path config = context.getDataDirectory().resolve("config.yml");
        String title = "BeanBoys";
        List<String> hide = List.of();
        if (Files.exists(config)) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(config.toFile());
            title = y.getString("title", title);
            hide = y.getStringList("hide");
        }
        List<Section> sections = new ArrayList<>(Sections.load(context.getDataDirectory().toAbsolutePath().getParent(), w -> context.getLogger().warn(w)));
        for (String id : hide) {
            sections.removeIf(s -> s.id().equals(id));
        }
        int columns = JavaView.columns(sections.size() + 1);
        int width = JavaView.width(columns);
        List<ActionButton> buttons = new ArrayList<>();
        for (Section s : sections) {
            buttons.add(JavaView.button(new Page.Button(s.name(), s.icon(), s.tip(), () -> { }), "s/" + s.id(), width, true));
        }
        buttons.add(JavaView.button(BeanMenuPlugin.GUIDE, "s/guide", width, true));
        ActionButton more = JavaView.button(new Page.Button("What's happening now", BeanMenuPlugin.NOW,
                "The day, your money and more", () -> { }), "s/home", 200, true);
        Component name = Component.text(title, NamedTextColor.GOLD, TextDecoration.BOLD);
        DialogBase base = DialogBase.builder(name).externalTitle(Component.text(title + " menu")).canCloseWithEscape(true).pause(false)
                .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE)
                .body(List.of(DialogBody.plainMessage(Component.text("What do you want to do?", NamedTextColor.GRAY)))).build();
        context.getLifecycleManager().registerEventHandler(RegistryEvents.DIALOG.compose().newHandler(event ->
                event.registry().register(key, b -> b.base(base).type(DialogType.multiAction(buttons, more, columns)))));
        for (TagKey<Dialog> tag : Set.of(DialogTagKeys.QUICK_ACTIONS, DialogTagKeys.PAUSE_SCREEN_ADDITIONS)) {
            context.getLifecycleManager().registerEventHandler(LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG).newHandler(event ->
                    event.registrar().addToTag(tag, List.of(key))));
        }
    }
}
