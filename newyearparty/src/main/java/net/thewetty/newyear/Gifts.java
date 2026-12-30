package net.thewetty.newyear;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Who was at the party, and who already has their gift.
 * The guest list is a file. "Has the gift" is a mark in the player's own data, saved together with their inventory,
 * so a crash can't leave someone with the items but not the mark, or the other way round.
 */
final class Gifts {
    private final NewYearPartyPlugin plugin;
    private final NamespacedKey key;
    private final int year;
    private final Set<UUID> guests = new LinkedHashSet<>();
    private final Set<UUID> toldFull = new HashSet<>();
    private boolean held;
    private boolean unreadable;

    Gifts(NewYearPartyPlugin plugin, int year) {
        this.plugin = plugin;
        this.year = year;
        this.key = new NamespacedKey(plugin, "gift-" + year);
        if (!Files.exists(file())) {
            return;
        }
        YamlConfiguration yml = new YamlConfiguration();
        try {
            yml.load(file().toFile());
            held = yml.getBoolean("held");
            yml.getStringList("guests").forEach(id -> guests.add(UUID.fromString(id)));
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            // Carrying on could hold the party twice or lose the guest list.
            unreadable = true;
            plugin.getLogger().log(Level.SEVERE, "Can't read " + file() + ". No party and no gifts until it is fixed: newyear reload", e);
        }
    }

    private Path file() {
        return new File(plugin.getDataFolder(), "party-" + year + ".yml").toPath();
    }

    boolean usable() {
        return !unreadable;
    }

    /** True once the countdown has reached midnight with someone there. It does not happen a second time. */
    boolean held() {
        return held;
    }

    int guestCount() {
        return guests.size();
    }

    /** Written down before anything is handed out. */
    void welcome(Iterable<? extends Player> players) {
        boolean changed = !held;
        held = true;
        for (Player p : players) {
            changed |= guests.add(p.getUniqueId());
        }
        if (changed) {
            save();
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("held", held);
        yml.set("guests", guests.stream().map(UUID::toString).toList());
        try {
            Path tmp = file().resolveSibling(file().getFileName() + ".tmp");
            Files.createDirectories(tmp.getParent());
            Files.writeString(tmp, yml.saveToString());
            Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Can't save the guest list " + file(), e);
        }
    }

    boolean has(Player p) {
        return p.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** Hands out what is still owed to the guests who are online and able to take it. */
    void handOut() {
        if (unreadable) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (guests.contains(p.getUniqueId()) && !has(p) && !p.isDead()) {
                give(p);
            }
        }
    }

    private void give(Player p) {
        List<ItemStack> items = items(p.getName());
        Inventory trial = Bukkit.createInventory(null, 36);
        ItemStack[] now = p.getInventory().getStorageContents();
        for (int i = 0; i < now.length; i++) {
            trial.setItem(i, now[i] == null ? null : now[i].clone());
        }
        if (!trial.addItem(items.stream().map(ItemStack::clone).toArray(ItemStack[]::new)).isEmpty()) {
            if (toldFull.add(p.getUniqueId())) {
                p.sendMessage(NewYearPartyPlugin.rupert("I have a New Year's gift for you, but your inventory is full. Make room for "
                        + items.size() + " items and it is yours."));
            }
            return;
        }
        // First the beans: BeanBank books them at once, and pays each id only once, so a crash here can't pay twice or not at all.
        if (beans() > 0) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    "bank payout " + p.getUniqueId() + " " + beans() + " newyear-" + year + " Happy New Year " + year);
        }
        p.getInventory().addItem(items.toArray(ItemStack[]::new));
        p.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        p.saveData();
        p.sendMessage(NewYearPartyPlugin.rupert("Happy New Year, " + p.getName() + "! Your gift: " + describe() + "."));
    }

    private int amount(String what, int normal, int max) {
        return Math.clamp(plugin.getConfig().getInt("gift." + what, normal), 0, max);
    }

    private int beans() {
        return Bukkit.getPluginManager().isPluginEnabled("BeanBank") ? amount("beans", 250, 1_000_000) : 0;
    }

    String describe() {
        List<String> parts = new ArrayList<>();
        if (plugin.getConfig().getBoolean("gift.keepsake", true)) {
            parts.add("a golden keepsake clock");
        }
        int rockets = amount("rockets", 16, 64);
        if (rockets > 0) {
            parts.add(rockets + (rockets == 1 ? " rocket" : " rockets"));
        }
        int cake = amount("cake", 1, 5);
        if (cake > 0) {
            parts.add(cake == 1 ? "a cake" : cake + " cakes");
        }
        if (beans() > 0) {
            parts.add(beans() + " beans");
        }
        return parts.isEmpty() ? "best wishes" : parts.size() == 1 ? parts.getFirst()
                : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.getLast();
    }

    private List<ItemStack> items(String name) {
        List<ItemStack> items = new ArrayList<>();
        if (plugin.getConfig().getBoolean("gift.keepsake", true)) {
            ItemStack clock = ItemStack.of(Material.CLOCK);
            clock.editMeta(m -> {
                m.customName(plain("Midnight " + year, NamedTextColor.GOLD));
                m.lore(List.of(plain(name + " was there when", NamedTextColor.GRAY),
                        plain("the clock struck " + year + ".", NamedTextColor.GRAY)));
                m.setEnchantmentGlintOverride(true);
            });
            items.add(clock);
        }
        int rockets = amount("rockets", 16, 64);
        if (rockets > 0) {
            ItemStack rocket = ItemStack.of(Material.FIREWORK_ROCKET, rockets);
            rocket.editMeta(FireworkMeta.class, m -> m.setPower(3));
            items.add(rocket);
        }
        for (int i = 0; i < amount("cake", 1, 5); i++) {
            items.add(ItemStack.of(Material.CAKE));
        }
        return items;
    }

    private static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }
}
