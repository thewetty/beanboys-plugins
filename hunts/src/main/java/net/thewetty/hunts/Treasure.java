package net.thewetty.hunts;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Container;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Meteors and dragonballs: ordinary items that can be traded, sold for beans, or spent on gear. */
final class Treasure implements Listener, TabExecutor {
    enum Kind {
        METEOR("Meteor", "meteors", Material.FIRE_CHARGE, NamedTextColor.GOLD, "Raises gear up to the normal limit."),
        DRAGONBALL("Dragonball", "dragonballs", Material.MAGMA_CREAM, NamedTextColor.RED, "Takes gear past the normal limit.");

        final String title;
        final String many;
        final Material look;
        final NamedTextColor colour;
        final String use;

        Kind(String title, String many, Material look, NamedTextColor colour, String use) {
            this.title = title;
            this.many = many;
            this.look = look;
            this.colour = colour;
            this.use = use;
        }

        String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        String count(int n) {
            return n + " " + (n == 1 ? id() : many);
        }
    }

    private final HuntsPlugin plugin;
    private final NamespacedKey key;
    YamlConfiguration settings = new YamlConfiguration();
    Squamas squamas;

    Treasure(HuntsPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "treasure");
    }

    void read() {
        File f = new File(plugin.getDataFolder(), "treasure.yml");
        if (!f.exists()) {
            plugin.saveResource("treasure.yml", false);
        }
        settings = YamlConfiguration.loadConfiguration(f);
        settings.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(plugin.getResource("treasure.yml"), StandardCharsets.UTF_8)));
        if (squamas == null) {
            squamas = new Squamas(plugin, this);
        }
        squamas.read();
    }

    // ---- the items --------------------------------------------------------------

    ItemStack item(Kind k, int n) {
        ItemStack s = new ItemStack(k.look, n);
        s.editMeta(m -> {
            m.displayName(Menus.plain(k.title, k.colour));
            m.lore(List.of(Menus.plain(k.use, NamedTextColor.GRAY), Menus.plain("Use it, or type /treasure", NamedTextColor.GRAY)));
            m.setEnchantmentGlintOverride(true);
            m.getPersistentDataContainer().set(key, PersistentDataType.STRING, k.id());
        });
        return s;
    }

    Kind kind(ItemStack s) {
        if (s == null || s.isEmpty() || !s.hasItemMeta()) {
            return null;
        }
        String id = s.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null ? null : id.equals("meteor") ? Kind.METEOR : id.equals("dragonball") ? Kind.DRAGONBALL : null;
    }

    int count(Player p, Kind k) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            n += kind(s) == k ? s.getAmount() : 0;
        }
        return n;
    }

    /** All or nothing. */
    boolean take(Player p, Kind k, int n) {
        if (n <= 0 || count(p, k) < n) {
            return false;
        }
        for (int i = 0; i < 36 && n > 0; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (kind(s) == k) {
                int some = Math.min(n, s.getAmount());
                n -= some;
                p.getInventory().setItem(i, s.getAmount() == some ? null : s.asQuantity(s.getAmount() - some));
            }
        }
        return true;
    }

    void give(Player p, Kind k, int n) {
        while (n > 0) {
            int some = Math.min(64, n);
            HuntsPlugin.hand(p, item(k, some));
            n -= some;
        }
    }

    /** What everyone hears, as in Conquer Online. */
    void shout(Player p, String how) {
        Bukkit.broadcast(Component.text(p.getName() + " found a dragonball " + how + "!", NamedTextColor.RED));
        p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
    }

    static boolean chance(double percent) {
        return ThreadLocalRandom.current().nextDouble(100) < percent;
    }

    // ---- where they come from -------------------------------------------------------

    void monster(Player p, Location at) {
        for (Kind k : Kind.values()) {
            int in = settings.getInt("monsters." + k.id() + ".one-in");
            if (in > 0 && ThreadLocalRandom.current().nextInt(in) == 0 && squamas.today(p, k.id(), settings.getInt("monsters." + k.id() + ".most"))) {
                at.getWorld().dropItemNaturally(at, item(k, 1));
                if (k == Kind.DRAGONBALL) {
                    shout(p, "on a monster");
                    at.getWorld().playSound(at, Sound.ITEM_TRIDENT_THUNDER, 1, 1.2f);
                    at.getWorld().playSound(at, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1.4f);
                } else {
                    p.sendActionBar(Menus.plain("A meteor fell out!", k.colour));
                    at.getWorld().playSound(at, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.5f, 1.2f);
                    at.getWorld().playSound(at, Sound.BLOCK_BELL_USE, 1, 1.6f);
                }
            }
        }
    }

    /** From a hunt or a boss. times: the danger level, or 1. */
    void spoils(Player p, String from, int times) {
        int n = settings.getInt(from + ".meteors") * times;
        if (n > 0) {
            give(p, Kind.METEOR, n);
            p.sendMessage(Menus.plain("You also get " + Kind.METEOR.count(n) + ". See /treasure", Kind.METEOR.colour));
        }
        if (chance(settings.getDouble(from + ".dragonball") * times)) {
            give(p, Kind.DRAGONBALL, 1);
            shout(p, from.equals("hunt") ? "on a hunt" : "in the boss's hoard");
        }
    }

    // ---- what they buy ----------------------------------------------------------------

    /** Meteors for the next level up to the normal limit. */
    int meteors(int level) {
        return Math.max(1, (level + 1) * settings.getInt("meteors-per-level"));
    }

    /** Dragonballs for the next level above normal, 0 if only shards will do. */
    int balls(int above) {
        List<Integer> l = settings.getIntegerList("dragonballs");
        return above >= 0 && above < l.size() ? l.get(above) : 0;
    }

    /** Beans through BeanBank. False if it didn't pay. Never call this from inside another command: it would only run afterwards. */
    boolean pay(Player p, int beans, String why) {
        if (!bank()) {
            return false;
        }
        List<String> said = new ArrayList<>();
        CommandSender ear = Bukkit.createCommandSender(c -> said.add(PlainTextComponentSerializer.plainText().serialize(c)));
        Bukkit.dispatchCommand(ear, "beanbank:bank payout " + p.getUniqueId() + " " + beans + " treasure-" + UUID.randomUUID() + " " + why);
        if (said.stream().anyMatch(s -> s.contains("Paid "))) {
            return true;
        }
        plugin.getLogger().warning("BeanBank did not pay " + beans + " to " + p.getName() + ": " + said);
        return false;
    }

    boolean bank() {
        return Bukkit.getPluginManager().isPluginEnabled("BeanBank");
    }

    private void sell(Player p, Kind k, int n) {
        int beans = settings.getInt("sell." + k.id()) * n;
        if (beans <= 0 || !take(p, k, n)) {
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 1, 0.7f);
            return;
        }
        // Saved before the money moves, so a crash can't leave somebody with both.
        p.saveData();
        if (!pay(p, beans, "Sold " + k.count(n))) {
            give(p, k, n);
            p.sendMessage(Menus.plain("The bank didn't answer, so you have your " + k.many + " back.", NamedTextColor.RED));
        }
        open(p);
    }

    private void melt(Player p) {
        if (take(p, Kind.METEOR, settings.getInt("meteors-for-dragonball"))) {
            give(p, Kind.DRAGONBALL, 1);
            p.playSound(p, Sound.BLOCK_SMITHING_TABLE_USE, 1, 0.7f);
            p.sendMessage(Menus.plain("The meteors melt into a dragonball.", Kind.DRAGONBALL.colour));
            open(p);
        } else {
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 1, 0.7f);
        }
    }

    void open(Player p) {
        int meteors = count(p, Kind.METEOR);
        int balls = count(p, Kind.DRAGONBALL);
        int need = settings.getInt("meteors-for-dragonball");
        Menus.Window w = Menus.window(27, "Treasure");
        button(w, 10, Kind.METEOR, 1, "Sell 1 meteor", price(Kind.METEOR, 1), meteors >= 1, who -> sell(who, Kind.METEOR, 1));
        button(w, 11, Kind.METEOR, Math.clamp(meteors, 1, 64), "Sell all meteors", "You have " + meteors + (meteors > 0 ? ". " + price(Kind.METEOR, meteors) : "."), meteors > 0,
                who -> sell(who, Kind.METEOR, count(who, Kind.METEOR)));
        if (need > 0) {
            button(w, 13, Kind.DRAGONBALL, 1, "Melt meteors", need + " meteors make 1 dragonball. You have " + meteors + ".", meteors >= need, this::melt);
        }
        button(w, 15, Kind.DRAGONBALL, 1, "Sell 1 dragonball", price(Kind.DRAGONBALL, 1) + " You have " + balls + ".", balls >= 1, who -> sell(who, Kind.DRAGONBALL, 1));
        w.inventory.setItem(16, Menus.icon(Material.ANVIL, 1, Menus.plain("Upgrade my gear", NamedTextColor.GOLD), List.of(Menus.plain("The item in your hand.", NamedTextColor.GRAY))));
        w.buttons.put(16, plugin.menus::upgrade);
        w.inventory.setItem(22, Menus.icon(Material.SUNFLOWER, 1, Menus.plain("Squamas", NamedTextColor.YELLOW),
                squamas.hint(p).stream().<Component>map(s -> Menus.plain(s, NamedTextColor.GRAY)).toList()));
        p.openInventory(w.inventory);
    }

    private String price(Kind k, int n) {
        int each = settings.getInt("sell." + k.id());
        return each <= 0 || !bank() ? "Can't be sold right now." : "For " + each * n + " beans.";
    }

    private void button(Menus.Window w, int slot, Kind k, int n, String name, String line, boolean can, java.util.function.Consumer<Player> does) {
        w.inventory.setItem(slot, Menus.icon(k.look, n, Menus.plain(name, can ? k.colour : NamedTextColor.DARK_GRAY), List.of(Menus.plain(line, NamedTextColor.GRAY))));
        w.buttons.put(slot, does);
    }

    // ---- they are not fire charges or magma cream -------------------------------------------

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick() || kind(e.getItem()) == null) {
            return;
        }
        e.setUseItemInHand(Event.Result.DENY);
        // Chests and doors still open as usual.
        if (e.getHand() == EquipmentSlot.HAND && (e.getAction() == Action.RIGHT_CLICK_AIR || !e.getClickedBlock().getType().isInteractable())) {
            Player p = e.getPlayer();
            Bukkit.getScheduler().runTask(plugin, () -> open(p));
        }
    }

    @EventHandler
    public void onCreeper(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof Creeper && kind(e.getPlayer().getInventory().getItem(e.getHand())) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        // A dropper only drops it, which is fine.
        if (e.getBlock().getType() == Material.DISPENSER && kind(e.getItem()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack s : e.getInventory().getMatrix()) {
            if (kind(s) != null) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Container c) {
            for (ItemStack s : c.getInventory().getContents()) {
                if (kind(s) != null) {
                    e.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        if (kind(e.getContents().getIngredient()) != null) {
            e.setCancelled(true);
        }
    }

    // ---- /treasure ---------------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(java.util.Locale.ROOT);
        if (what.equals("squamas") && s instanceof Player p) {
            squamas.hint(p).forEach(line -> p.sendMessage(Menus.plain(line, NamedTextColor.YELLOW)));
            return true;
        }
        if (!what.isEmpty() && s.hasPermission("hunts.admin")) {
            admin(s, what, a);
        } else if (s instanceof Player p) {
            open(p);
        } else {
            s.sendMessage("/treasure give <player> <meteor|dragonball> [number] | places | again | move confirm | grinders [forget]");
        }
        return true;
    }

    private void admin(CommandSender s, String what, String[] a) {
        switch (what) {
            case "give" -> {
                Player to = a.length > 2 ? Bukkit.getPlayerExact(a[1]) : null;
                Kind k = a.length > 2 ? java.util.Arrays.stream(Kind.values()).filter(x -> x.id().equalsIgnoreCase(a[2])).findFirst().orElse(null) : null;
                int n;
                try {
                    n = a.length > 3 ? Integer.parseInt(a[3]) : 1;
                } catch (NumberFormatException e) {
                    n = 0;
                }
                if (to == null || k == null || n < 1 || n > 640) {
                    s.sendMessage("/treasure give <player who is online> <meteor|dragonball> [1 to 640]");
                    return;
                }
                give(to, k, n);
                s.sendMessage("Gave " + to.getName() + " " + k.count(n) + ".");
            }
            case "grinders" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("forget")) {
                    plugin.grinders.forget();
                    s.sendMessage("All forgotten. Real ones are noticed again by themselves.");
                } else {
                    plugin.grinders.list().forEach(s::sendMessage);
                }
            }
            case "places" -> squamas.list().forEach(s::sendMessage);
            case "again" -> {
                squamas.again();
                s.sendMessage("All squamas are back, and everyone's daily limits start over.");
            }
            case "move" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("confirm")) {
                    squamas.move();
                    s.sendMessage("Looking for new places. See /treasure places in a minute.");
                } else {
                    s.sendMessage("This forgets every squama's place and looks for new ones. Type /treasure move confirm");
                }
            }
            default -> s.sendMessage("/treasure give <player> <meteor|dragonball> [number] | places | again | move confirm | grinders [forget]");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        boolean op = s.hasPermission("hunts.admin");
        List<String> all = a.length == 1 ? op ? List.of("squamas", "give", "places", "again", "move", "grinders") : List.of("squamas")
                : a.length == 2 && op && a[0].equals("give") ? null : a.length == 3 && op && a[0].equals("give") ? List.of("meteor", "dragonball") : List.of();
        return all == null ? null : all.stream().filter(x -> x.startsWith(a[a.length - 1].toLowerCase(java.util.Locale.ROOT))).toList();
    }
}
