package net.thewetty.daycounter;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

public final class DayCounterPlugin extends JavaPlugin implements Listener {
    private static final long DAY = 24000L;

    /** The pack's shader moves text in exactly these colours to the corner. Change them in both places. */
    private static final TextColor DAY_COLOR = TextColor.color(255, 243, 83);
    private static final ShadowColor DAY_SHADOW = ShadowColor.shadowColor(63, 61, 21, 255);
    private static final TextColor NIGHT_COLOR = TextColor.color(147, 229, 253);
    private static final ShadowColor NIGHT_SHADOW = ShadowColor.shadowColor(37, 57, 63, 255);
    private static final Key CORNER_FONT = Key.key("daycounter", "corner");

    /** A boss bar whose bar the pack makes invisible, so only its text is left. */
    private final BossBar bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
    /** Players whose game has loaded the pack. Without it the counter would be a bar in the top middle. */
    private final Set<UUID> packLoaded = new HashSet<>();
    private UUID packId;
    private NamespacedKey hiddenKey;
    private long lastDay;
    private String shownName;
    private BukkitRunnable typing;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        hiddenKey = new NamespacedKey(this, "hidden");
        lastDay = rawDay();
        getServer().getPluginManager().registerEvents(this, this);
        updateBar();
        Bukkit.getOnlinePlayers().forEach(this::sendPack);
        getServer().getScheduler().runTaskTimer(this, this::check, 10L, 10L);
    }

    @Override
    public void onDisable() {
        Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(bar));
    }

    // ---- time ----------------------------------------------------------

    private static World overworld() {
        return Bukkit.getWorlds().getFirst();
    }

    private static long rawDay() {
        return Math.floorDiv(overworld().getFullTime(), DAY);
    }

    private String dayNumber() {
        return String.format(Locale.US, "%,d", rawDay() + getConfig().getLong("day-offset"));
    }

    private void check() {
        long day = rawDay();
        updateBar();
        // Only moving forward is a new day. Someone turning time back is not.
        if (day > lastDay && getConfig().getBoolean("popup.enabled", true)) {
            popup();
        }
        lastDay = day;
    }

    // ---- running counter -----------------------------------------------

    private void updateBar() {
        long time = Math.floorMod(overworld().getFullTime(), DAY);
        // Beds work from 12542 to 23459 in clear weather, which is what players think of as night.
        boolean night = time >= 12542 && time < 23460;
        String text = (night ? "\uE002" : "\uE001") + " Day " + dayNumber();
        if (!text.equals(shownName)) {
            shownName = text;
            // Zero total width makes the text start exactly mid-screen, which is where the shader expects it.
            bar.name(Component.text(text + back(width(text)), night ? NIGHT_COLOR : DAY_COLOR)
                    .shadowColor(night ? NIGHT_SHADOW : DAY_SHADOW)
                    .font(CORNER_FONT));
        }
    }

    /** Width in pixels, including the 1 pixel gap after each letter. */
    private static int width(String text) {
        int w = 0;
        for (char c : text.toCharArray()) {
            w += switch (c) {
                case ',' -> 2;
                case ' ' -> 4;
                case '\uE001' -> 8;
                case '\uE002' -> 7;
                default -> 6;
            };
        }
        return w;
    }

    /** Invisible characters from the pack that move back by this many pixels. */
    private static String back(int pixels) {
        StringBuilder out = new StringBuilder();
        for (int bit = 0; bit < 8; bit++) {
            if ((pixels & (1 << bit)) != 0) {
                out.append((char) (0xE010 + bit));
            }
        }
        return out.toString();
    }

    private boolean isHidden(Player p) {
        return p.getPersistentDataContainer().has(hiddenKey, PersistentDataType.BYTE);
    }

    private void showOrHide(Player p) {
        if (getConfig().getBoolean("counter.enabled", true) && !isHidden(p) && packLoaded.contains(p.getUniqueId())) {
            p.showBossBar(bar);
        } else {
            p.hideBossBar(bar);
        }
    }

    private void sendPack(Player p) {
        String url = getConfig().getString("resource-pack.url", "");
        String sha1 = getConfig().getString("resource-pack.sha1", "").toLowerCase(Locale.ROOT);
        if (url.isBlank() || sha1.isBlank()) {
            return;
        }
        packId = UUID.nameUUIDFromBytes(("daycounter:" + sha1).getBytes());
        p.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(packId, URI.create(url), sha1))
                .prompt(Component.text(getConfig().getString("resource-pack.prompt", "")))
                .required(false)
                .replace(false)
                .build());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sendPack(e.getPlayer());
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        if (!e.getID().equals(packId)) {
            return;
        }
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED -> packLoaded.add(e.getPlayer().getUniqueId());
            case ACCEPTED, DOWNLOADED -> { }
            default -> packLoaded.remove(e.getPlayer().getUniqueId());
        }
        showOrHide(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        packLoaded.remove(e.getPlayer().getUniqueId());
    }

    // ---- popup ---------------------------------------------------------

    private static Duration ticks(int n) {
        return Duration.ofMillis(n * 50L);
    }

    private void popup() {
        if (typing != null) {
            typing.cancel();
        }
        String text = "DAY " + dayNumber();
        int fadeIn = Math.max(0, getConfig().getInt("popup.fade-in-ticks", 15));
        int perLetter = Math.max(1, getConfig().getInt("popup.ticks-per-letter", 4));
        int stay = Math.max(1, getConfig().getInt("popup.stay-ticks", 50));
        int fadeOut = Math.max(0, getConfig().getInt("popup.fade-out-ticks", 30));
        // Only players who saw it start, so nobody joins halfway through the word.
        Audience audience = Audience.audience(List.copyOf(Bukkit.getOnlinePlayers()));

        // The typing cursor fades in first. Later letters must not fade, or each one would blink.
        show(audience, "", true, fadeIn, perLetter + 40, 0);
        typing = new BukkitRunnable() {
            private int typed;

            @Override
            public void run() {
                typed++;
                while (typed < text.length() && text.charAt(typed - 1) == ' ') {
                    typed++;
                }
                boolean done = typed >= text.length();
                show(audience, text.substring(0, typed), !done, 0, done ? stay : perLetter + 40, done ? fadeOut : 0);
                click(audience, done);
                if (done) {
                    cancel();
                    typing = null;
                }
            }
        };
        typing.runTaskTimer(this, fadeIn + 5L, perLetter);
    }

    private static void show(Audience to, String typed, boolean cursor, int fadeIn, int stay, int fadeOut) {
        to.sendTitlePart(TitlePart.TIMES, Title.Times.times(ticks(fadeIn), ticks(stay), ticks(fadeOut)));
        to.sendTitlePart(TitlePart.SUBTITLE, Component.empty());
        Component text = Component.text(typed, NamedTextColor.GOLD);
        to.sendTitlePart(TitlePart.TITLE, cursor ? text.append(Component.text("_", NamedTextColor.GRAY)) : text);
    }

    private void click(Audience to, boolean last) {
        float volume = (float) getConfig().getDouble("sound.volume", 0.5);
        if (volume <= 0) {
            return;
        }
        // Real keys never sound quite the same twice, and the last one lands a bit heavier.
        float pitch = (float) getConfig().getDouble("sound.pitch", 1.8)
                + ThreadLocalRandom.current().nextFloat(-0.12f, 0.12f) - (last ? 0.4f : 0f);
        to.playSound(Sound.sound(Key.key(getConfig().getString("sound.key", "minecraft:block.stone_button.click_on")),
                Sound.Source.MASTER, volume, Math.clamp(pitch, 0.5f, 2f)), Sound.Emitter.self());
    }

    // ---- command -------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0) {
            if (!sender.hasPermission("daycounter.admin")) {
                sender.sendMessage(Component.text("Type /daycounter to hide or show your day counter."));
                return true;
            }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "test" -> {
                    popup();
                    sender.sendMessage(Component.text("Playing the new day popup. Today is day " + dayNumber() + "."));
                }
                case "reload" -> {
                    reloadConfig();
                    updateBar();
                    Bukkit.getOnlinePlayers().forEach(p -> {
                        sendPack(p);
                        showOrHide(p);
                    });
                    sender.sendMessage(Component.text("DayCounter reloaded. Today is day " + dayNumber() + "."));
                }
                default -> sender.sendMessage(Component.text("Use /daycounter, /daycounter test or /daycounter reload."));
            }
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Today is day " + dayNumber() + ". Use: daycounter test, daycounter reload."));
            return true;
        }
        boolean hide = !isHidden(p);
        if (hide) {
            p.getPersistentDataContainer().set(hiddenKey, PersistentDataType.BYTE, (byte) 1);
        } else {
            p.getPersistentDataContainer().remove(hiddenKey);
        }
        showOrHide(p);
        p.sendMessage(Component.text(hide ? "Day counter hidden. Type /daycounter to bring it back." : "Day counter shown."));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 && sender.hasPermission("daycounter.admin") ? List.of("test", "reload") : List.of();
    }
}
