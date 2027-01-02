package net.thewetty.hunts;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

public final class HuntsPlugin extends JavaPlugin implements Listener {
    static final String TAG = "hunts_monster";
    private static final String[] ROMAN = {"0", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX"};

    Store store;
    Gear gear;
    Sites finder;
    Menus menus;
    Treasure treasure;
    Grinders grinders;
    List<Place> places = List.of();
    List<Hunt.Danger> dangers = List.of();
    final Set<Hunt> hunts = new HashSet<>();
    private final Map<UUID, Location> comeBack = new HashMap<>();
    private final Map<UUID, Long> lastMonster = new HashMap<>();
    private NamespacedKey siteKey;
    private int seconds;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        siteKey = new NamespacedKey(this, "site");
        store = new Store(this);
        gear = new Gear(this);
        finder = new Sites(this);
        menus = new Menus(this);
        treasure = new Treasure(this);
        getDataFolder().mkdirs();
        grinders = new Grinders(this);
        read();
        getCommand("treasure").setExecutor(treasure);
        for (Listener l : List.of(this, gear, menus, treasure, grinders)) {
            getServer().getPluginManager().registerEvents(l, this);
        }
        listenToBosses();
        Bukkit.getWorlds().forEach(w -> w.getEntities().stream().filter(e -> e.getScoreboardTags().contains(TAG)).forEach(Entity::remove));
        Bukkit.getScheduler().runTaskTimer(this, () -> List.copyOf(hunts).forEach(Hunt::tick), 1, 1);
        Bukkit.getScheduler().runTaskTimer(this, () -> treasure.squamas.tick(), 10, 10);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            List.copyOf(hunts).forEach(Hunt::second);
            if (++seconds % 5 == 0) {
                finder.tick(seconds / 5);
            }
        }, 20, 20);
    }

    @Override
    public void onDisable() {
        for (Hunt h : List.copyOf(hunts)) {
            h.lose("The server is restarting, so the hunt stops here. Your compass still works.");
        }
        store.save();
    }

    private void read() {
        reloadConfig();
        places = Place.read(this);
        gear.read();
        treasure.read();
        List<Hunt.Danger> list = new ArrayList<>();
        for (Map<?, ?> m : getConfig().getMapList("dangers")) {
            list.add(new Hunt.Danger(list.size() + 1, num(m, "heavy"), num(m, "leader"), num(m, "monster"), (int) num(m, "crew"), (int) num(m, "shards")));
        }
        dangers = List.copyOf(list);
    }

    private static double num(Map<?, ?> m, String key) {
        return m.get(key) instanceof Number n ? n.doubleValue() : 1;
    }

    static String roman(int n) {
        return n >= 0 && n < ROMAN.length ? ROMAN[n] : Integer.toString(n);
    }

    static String structureKey(org.bukkit.generator.structure.Structure s) {
        NamespacedKey k = io.papermc.paper.registry.RegistryAccess.registryAccess().getRegistry(io.papermc.paper.registry.RegistryKey.STRUCTURE).getKey(s);
        return k == null ? "unknown" : k.toString();
    }

    private Place place(String id) {
        return places.stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }

    // ---- bosses ---------------------------------------------------------------

    /** BossNights 1.3.0 says who beat a boss. Without it, or with an older one, bosses just give no shards. */
    private void listenToBosses() {
        Plugin bosses = getServer().getPluginManager().getPlugin("BossNights");
        if (bosses == null || !bosses.isEnabled()) {
            return;
        }
        try {
            Class<? extends Event> won = Class.forName("net.thewetty.bossnights.BossBeatenEvent", true, bosses.getClass().getClassLoader()).asSubclass(Event.class);
            var fighters = won.getMethod("getFighters");
            getServer().getPluginManager().registerEvent(won, this, EventPriority.MONITOR, (l, e) -> {
                if (!won.isInstance(e)) {
                    return;
                }
                try {
                    int n = getConfig().getInt("shards-per-boss");
                    for (Object id : (Collection<?>) fighters.invoke(e)) {
                        Player p = Bukkit.getPlayer((UUID) id);
                        store.pay((UUID) id, p, n, 0);
                        if (p != null) {
                            p.sendMessage(Menus.plain("You also win " + Menus.shards(n) + " for your gear: /hunts upgrade", NamedTextColor.LIGHT_PURPLE));
                            treasure.spoils(p, "boss", 1);
                        }
                    }
                } catch (ReflectiveOperationException x) {
                    getLogger().warning("Could not read who beat the boss: " + x);
                }
            }, this);
            getLogger().info("Beaten bosses give shards.");
        } catch (ReflectiveOperationException e) {
            getLogger().info("This BossNights doesn't say who won, so bosses give no shards. 1.3.0 does.");
        }
    }

    // ---- compasses ---------------------------------------------------------------

    private ItemStack compass(Site s) {
        ItemStack c = new ItemStack(Material.COMPASS);
        Place place = place(s.place);
        c.editMeta(CompassMeta.class, m -> {
            m.displayName(Menus.plain("Hunter's Compass", NamedTextColor.GOLD));
            m.lore(List.of(Menus.plain("Points to a place nobody has been to.", NamedTextColor.GRAY),
                    Menus.plain((place == null ? s.place : HuntsPlugin.nice(place.dimension().getKey())) + ", around " + s.x + " " + s.z, NamedTextColor.GRAY),
                    Menus.plain("Hold and use it there to begin.", NamedTextColor.GRAY)));
            m.setLodestoneTracked(false);
            if (place != null && place.world() != null) {
                m.setLodestone(new Location(place.world(), s.x, 64, s.z));
            }
            m.setMaxStackSize(1);
            m.getPersistentDataContainer().set(siteKey, PersistentDataType.STRING, s.id);
        });
        return c;
    }

    static String nice(String key) {
        StringBuilder b = new StringBuilder();
        for (String w : key.split("_")) {
            b.append(b.isEmpty() ? "" : " ").append(w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return b.toString();
    }

    private String siteOf(ItemStack s) {
        return s == null || s.getType() != Material.COMPASS || !s.hasItemMeta() ? null
                : s.getItemMeta().getPersistentDataContainer().get(siteKey, PersistentDataType.STRING);
    }

    static void hand(Player p, ItemStack s) {
        p.getInventory().addItem(s).values().forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest).setOwner(p.getUniqueId()));
    }

    private long unfinished(Player p) {
        return store.sites.values().stream().filter(s -> p.getUniqueId().equals(s.owner)).count();
    }

    private void search(Player p, String how) {
        if (!Hunt.fights(p) || !p.hasPermission("hunts.play") || unfinished(p) >= getConfig().getInt("most-compasses")) {
            return;
        }
        int points = store.points(p) + getConfig().getInt("points." + how);
        store.setPoints(p, points);
        if (points >= 100 && give(p)) {
            store.setPoints(p, 0);
        }
    }

    /** One from the dimension the player is in, if there is one, else any. */
    private boolean give(Player p) {
        List<Site> free = store.sites.values().stream().filter(s -> s.owner == null && place(s.place) != null).toList();
        Site s = free.stream().filter(x -> place(x.place).world() == p.getWorld()).findFirst().orElse(free.isEmpty() ? null : free.getFirst());
        if (s == null) {
            return false;
        }
        s.owner = p.getUniqueId();
        store.save();
        hand(p, compass(s));
        p.sendMessage(Menus.plain("You found a Hunter's Compass. ", NamedTextColor.GOLD).append(Component.text("It points to a place nobody has been to. Bring friends.", NamedTextColor.GRAY)));
        p.playSound(p, Sound.ITEM_LODESTONE_COMPASS_LOCK, 1, 1);
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChest(LootGenerateEvent e) {
        if (!e.isPlugin() && e.getInventoryHolder() != null && e.getEntity() instanceof Player p) {
            search(p, "chest");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent e) {
        Player p = e.getEntity().getKiller();
        if (p == null || !(e.getEntity() instanceof Enemy) || e.getEntity().getScoreboardTags().stream().anyMatch(t -> t.equals(TAG) || t.startsWith("bossnights_"))) {
            return;
        }
        boolean hunted = grinders.hunted(e.getEntity());
        if (e.getEntity() instanceof Enderman || e.getEntity().fromMobSpawner()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastMonster.getOrDefault(p.getUniqueId(), 0L) >= 5000) {
            lastMonster.put(p.getUniqueId(), now);
            search(p, "monster");
            if (hunted && Hunt.fights(p) && p.hasPermission("hunts.play")) {
                treasure.monster(p, e.getEntity().getLocation());
            }
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        String id = siteOf(e.getItem());
        if (id == null || !e.getAction().isRightClick() && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        Site s = store.sites.get(id);
        if (s == null) {
            p.getInventory().setItem(e.getHand(), null);
            p.sendMessage(Menus.plain("That hunt is over, and the compass crumbles.", NamedTextColor.GRAY));
            return;
        }
        Place place = place(s.place);
        World w = place == null ? null : place.world();
        if (w == null) {
            p.sendMessage(Menus.plain("That place can't be reached right now.", NamedTextColor.RED));
            return;
        }
        if (w != p.getWorld()) {
            p.sendMessage(Menus.plain("It points to " + nice(place.dimension().getKey()) + ", around " + s.x + " " + s.z + ".", NamedTextColor.YELLOW));
            return;
        }
        if (hunts.stream().anyMatch(h -> h.site == s)) {
            p.sendMessage(Menus.plain("The hunt is already on.", NamedTextColor.YELLOW));
            return;
        }
        double far = Math.hypot(p.getX() - s.x, p.getZ() - s.z);
        BoundingBox box = far < 200 ? box(w, s) : null;
        if (box == null) {
            p.sendActionBar(Menus.plain(Math.round(far) + " blocks to go", NamedTextColor.GOLD));
            return;
        }
        if (!box.clone().expand(10).contains(p.getLocation().toVector())) {
            double up = box.getCenterY() - p.getY();
            p.sendMessage(Menus.plain("The place is close: around " + (int) box.getCenterX() + " " + (int) box.getCenterY() + " " + (int) box.getCenterZ()
                    + (Math.abs(up) > 12 ? up < 0 ? ", below you." : ", above you." : ".") + " Go inside to begin.", NamedTextColor.YELLOW));
            return;
        }
        menus.dangers(p, s);
    }

    private static BoundingBox box(World w, Site s) {
        // Only once the land is there: asking earlier would make the server generate it on the spot.
        if (!w.isChunkLoaded(s.x >> 4, s.z >> 4) && !w.isChunkGenerated(s.x >> 4, s.z >> 4)) {
            return null;
        }
        for (GeneratedStructure g : w.getStructures(s.x >> 4, s.z >> 4)) {
            if (structureKey(g.getStructure()).equals(s.structure)) {
                return g.getBoundingBox();
            }
        }
        return new BoundingBox(s.x - 24, w.getMinHeight(), s.z - 24, s.x + 24, w.getMaxHeight(), s.z + 24);
    }

    List<Player> crewNear(Player p) {
        return p.getWorld().getPlayers().stream().filter(o -> Hunt.fights(o) && !o.isDead() && o.getLocation().distanceSquared(p.getLocation()) <= Hunt.REACH * Hunt.REACH).toList();
    }

    void begin(Player p, Site s, Hunt.Danger d) {
        List<Player> crew = crewNear(p);
        String no = !store.sites.containsKey(s.id) ? "That hunt is over." : hunts.stream().anyMatch(h -> h.site == s) ? "The hunt is already on."
                : !Hunt.fights(p) || p.isDead() ? "Not like this." : d.level() > store.danger(p) + 1 ? "Beat danger " + roman(d.level() - 1) + " first."
                : crew.size() < d.crew() ? "Danger " + roman(d.level()) + " needs a crew of " + d.crew() + " here." : null;
        Place place = place(s.place);
        if (no != null || place == null || place.world() != p.getWorld() || Math.hypot(p.getX() - s.x, p.getZ() - s.z) > 200) {
            p.sendMessage(Menus.plain(no == null ? "Go back to the place first." : no, NamedTextColor.RED));
            return;
        }
        hunts.add(new Hunt(this, s, place, d, p.getLocation(), crew));
    }

    // ---- the fight ------------------------------------------------------------------

    private Hunt huntOf(Entity e) {
        return e instanceof LivingEntity l && l.getScoreboardTags().contains(TAG) ? hunts.stream().filter(h -> h.ours(l)).findFirst().orElse(null) : null;
    }

    static Entity source(Entity damager) {
        return damager instanceof Projectile pr && pr.getShooter() instanceof Entity by ? by : damager instanceof Tameable t && t.getOwner() instanceof Player o ? o : damager;
    }

    /** Before HIGH, so that plugins which add or take a share still can. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        Hunt h = huntOf(e.getEntity());
        if (h != null) {
            if (e.getCause() == EntityDamageEvent.DamageCause.KILL) {
                return;
            }
            Entity by = e instanceof EntityDamageByEntityEvent b ? source(b.getDamager()) : null;
            if (!(by instanceof Player p)) {
                // Lava, falls and each other don't do the crew's work.
                if (by != null || e.getEntity() == h.leader) {
                    e.setCancelled(true);
                }
                return;
            }
            h.hits.merge(p.getUniqueId(), 1, Integer::sum);
            h.crew.add(p.getUniqueId());
            Entity direct = ((EntityDamageByEntityEvent) e).getDamager();
            ItemStack weapon = direct instanceof AbstractArrow a ? a.getWeapon() : direct == p ? p.getInventory().getItemInMainHand() : null;
            e.setDamage(h.hurt((LivingEntity) e.getEntity(), e.getDamage() * gear.weaponFactor(weapon)));
            return;
        }
        if (e.getEntity() instanceof Player p && e instanceof EntityDamageByEntityEvent b) {
            Entity by = source(b.getDamager());
            Hunt theirs = huntOf(by);
            if (theirs != null) {
                e.setDamage(theirs.rawHit((LivingEntity) by));
                soften(e, p);
            }
        }
    }

    /** Takes the extra Protection off what is left after armor. Armor counts for more against small hits, so this looks for the right size. */
    private void soften(EntityDamageEvent e, Player p) {
        double factor = gear.armorFactor(p);
        double raw = e.getDamage();
        double want = e.getFinalDamage() * factor;
        if (factor >= 1 || want <= 0) {
            return;
        }
        if (p.getAbsorptionAmount() > 0) {
            e.setDamage(raw * factor);
            return;
        }
        double low = 0;
        double high = raw;
        for (int i = 0; i < 14; i++) {
            double mid = (low + high) / 2;
            e.setDamage(mid);
            if (e.getFinalDamage() > want) {
                high = mid;
            } else {
                low = mid;
            }
        }
        e.setDamage(low);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(EntityCombustEvent e) {
        if (!(e instanceof EntityCombustByEntityEvent) && e.getEntity().getScoreboardTags().contains(TAG)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player || !e.getEntity().getScoreboardTags().contains(TAG)) {
            return;
        }
        e.getDrops().clear();
        e.setDroppedExp(0);
        Hunt h = huntOf(e.getEntity());
        if (h != null && h.leader == e.getEntity()) {
            Bukkit.getScheduler().runTask(this, h::win);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onFall(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        for (Hunt h : List.copyOf(hunts)) {
            if (h.crew.contains(p.getUniqueId()) && h.near(p.getLocation(), 80)) {
                e.setKeepInventory(true);
                e.getDrops().clear();
                e.setKeepLevel(true);
                e.setDroppedExp(0);
                h.fell(p);
                comeBack.put(p.getUniqueId(), h.gate);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        Location at = comeBack.remove(e.getPlayer().getUniqueId());
        if (at != null) {
            e.setRespawnLocation(at);
            Bukkit.getScheduler().runTask(this, () -> e.getPlayer().setNoDamageTicks(80));
        }
    }

    /** Hunt monsters are never saved, but another plugin or a crash could leave one behind. */
    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        e.getEntities().stream().filter(x -> x.getScoreboardTags().contains(TAG) && huntOf(x) == null).forEach(Entity::remove);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        hunts.forEach(h -> h.left(e.getPlayer()));
        lastMonster.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        int n = store.collect(e.getPlayer());
        if (n > 0) {
            Bukkit.getScheduler().runTaskLater(this, () -> e.getPlayer().sendMessage(Menus.plain("While you were away you won " + Menus.shards(n) + ". See /hunts", NamedTextColor.LIGHT_PURPLE)), 60);
        }
    }

    void won(Hunt h, int time) {
        store.sites.remove(h.site.id);
        Set<UUID> helped = new HashSet<>(h.hits.keySet());
        List<String> names = new ArrayList<>();
        for (UUID id : helped) {
            Player p = Bukkit.getPlayer(id);
            store.pay(id, p, h.danger.shards(), h.danger.level());
            String name = p != null ? p.getName() : Bukkit.getOfflinePlayer(id).getName();
            names.add(name == null ? "someone" : name);
            int beans = getConfig().getInt("beans-per-danger") * h.danger.level();
            if (beans > 0 && getServer().getPluginManager().isPluginEnabled("BeanBank")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "beanbank:bank payout " + id + " " + beans + " hunt-" + h.site.id + " Hunt won");
            }
            if (p != null) {
                p.giveExp(getConfig().getInt("experience-per-danger") * h.danger.level());
                p.showTitle(Title.title(Component.text("Hunt won", NamedTextColor.GOLD), Component.text("+" + Menus.shards(h.danger.shards()), NamedTextColor.LIGHT_PURPLE)));
                p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
                p.sendMessage(Menus.plain("You have " + Menus.shards(store.shards(p)) + ". Hold your gear and type /hunts upgrade", NamedTextColor.LIGHT_PURPLE));
                treasure.spoils(p, "hunt", h.danger.level());
                for (int i = 0; i < p.getInventory().getSize(); i++) {
                    if (h.site.id.equals(siteOf(p.getInventory().getItem(i)))) {
                        p.getInventory().setItem(i, null);
                    }
                }
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        List<String> best = store.best.get(h.danger.level());
        boolean record = best == null || best.isEmpty() || time < Integer.parseInt(best.getFirst());
        if (record) {
            List<String> line = new ArrayList<>(List.of(Integer.toString(time)));
            line.addAll(names);
            store.best.put(h.danger.level(), line);
        }
        store.save();
        Bukkit.broadcast(Component.text(String.join(", ", names) + " beat a danger " + roman(h.danger.level()) + " hunt in " + clock(time) + (record ? ", the fastest so far!" : "."), NamedTextColor.GOLD));
        new HuntWonEvent(h.danger.level(), helped).callEvent();
    }

    private static String clock(int s) {
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    // ---- commands -------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String what = a.length == 0 ? "" : a[0].toLowerCase(java.util.Locale.ROOT);
        Player me = s instanceof Player p ? p : null;
        switch (what) {
            case "upgrade" -> {
                if (me != null) {
                    menus.upgrade(me);
                }
                return true;
            }
            case "compass" -> {
                if (me != null) {
                    again(me);
                }
                return true;
            }
            case "top" -> {
                top(s);
                return true;
            }
            case "give", "shards", "danger", "stop", "status", "reload", "find" -> {
                if (!s.hasPermission("hunts.admin")) {
                    break;
                }
                admin(s, what, a);
                return true;
            }
            default -> {
            }
        }
        if (me == null) {
            s.sendMessage("/hunts give <player> | shards <player> <number to add> | danger <player> <highest beaten> | status | stop | find | reload");
            return true;
        }
        me.sendMessage(Menus.plain("You have " + Menus.shards(store.shards(me)) + ". Highest danger beaten: " + roman(store.danger(me)) + ".", NamedTextColor.GOLD));
        for (Site site : store.sites.values()) {
            Place p = place(site.place);
            if (me.getUniqueId().equals(site.owner) && p != null) {
                me.sendMessage(Menus.plain("Your compass points to " + nice(p.dimension().getKey()) + ", around " + site.x + " " + site.z + ".", NamedTextColor.GRAY));
            }
        }
        me.sendMessage(Menus.plain("/hunts upgrade: better gear. /hunts compass: a lost compass again. /hunts top: best crews.", NamedTextColor.GRAY));
        return true;
    }

    private void again(Player p) {
        Set<String> has = new HashSet<>();
        for (ItemStack i : p.getInventory().getContents()) {
            has.add(siteOf(i));
        }
        int n = 0;
        for (Site site : store.sites.values()) {
            if (p.getUniqueId().equals(site.owner) && !has.contains(site.id)) {
                hand(p, compass(site));
                n++;
            }
        }
        p.sendMessage(Menus.plain(n > 0 ? "Here it is again." : unfinished(p) > 0 ? "You have it with you." : "You have no compass yet. They turn up in old chests and from monsters.", NamedTextColor.YELLOW));
    }

    private void top(CommandSender s) {
        if (store.best.isEmpty()) {
            s.sendMessage(Menus.plain("No crew has won a hunt yet.", NamedTextColor.YELLOW));
        }
        new TreeMap<>(store.best).descendingMap().forEach((d, line) -> s.sendMessage(Menus.plain("Danger " + roman(d) + ": " + clock(Integer.parseInt(line.getFirst()))
                + " by " + String.join(", ", line.subList(1, line.size())), NamedTextColor.GOLD)));
    }

    private void admin(CommandSender s, String what, String[] a) {
        Player to = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
        switch (what) {
            case "give" -> s.sendMessage(to == null ? "No such player online." : give(to) ? "Gave " + to.getName() + " a compass." : "No place is ready yet. Try again in a few minutes.");
            case "shards", "danger" -> {
                int n;
                try {
                    n = Integer.parseInt(a.length > 2 ? a[2] : "");
                } catch (NumberFormatException e) {
                    s.sendMessage(what.equals("shards") ? "/hunts shards <player> <number to add>" : "/hunts danger <player> <highest beaten>");
                    return;
                }
                if (to == null) {
                    s.sendMessage("No such player online.");
                    return;
                }
                if (what.equals("danger")) {
                    store.setDanger(to, Math.clamp(n, 0, dangers.size()));
                    s.sendMessage(to.getName() + " may now start danger " + roman(Math.min(dangers.size(), store.danger(to) + 1)) + ".");
                    return;
                }
                store.setShards(to, store.shards(to) + n);
                s.sendMessage(to.getName() + " has " + Menus.shards(store.shards(to)) + ".");
            }
            case "stop" -> {
                int n = hunts.size();
                List.copyOf(hunts).forEach(h -> h.lose("The hunt was stopped. Your compass still works."));
                s.sendMessage(n + " stopped.");
            }
            case "find" -> {
                for (Place p : places) {
                    long before = finder.total;
                    Site found = finder.look(p, false);
                    s.sendMessage(p.id() + ": " + (found == null ? "nothing this time" : found.structure + " " + found.x + " " + found.z) + ", " + (finder.total - before) + " ms");
                }
            }
            case "reload" -> {
                read();
                s.sendMessage("Settings read again: " + places.size() + " dimensions, " + dangers.size() + " danger levels.");
            }
            default -> {
                hunts.forEach(h -> s.sendMessage("Running: " + h.status()));
                for (Place p : places) {
                    s.sendMessage(p.id() + ": " + store.sites.values().stream().filter(x -> x.place.equals(p.id()) && x.owner == null).count() + " places ready, "
                            + store.sites.values().stream().filter(x -> x.place.equals(p.id()) && x.owner != null).count() + " with players");
                }
                s.sendMessage("Searches since the start: " + finder.tries + ", slowest " + finder.slowest + " ms, average " + (finder.tries == 0 ? 0 : finder.total / finder.tries) + " ms");
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 1) {
            List<String> all = new ArrayList<>(List.of("upgrade", "compass", "top"));
            if (s.hasPermission("hunts.admin")) {
                all.addAll(List.of("give", "shards", "danger", "status", "stop", "find", "reload"));
            }
            return all.stream().filter(x -> x.startsWith(a[0].toLowerCase(java.util.Locale.ROOT))).toList();
        }
        return a.length == 2 && List.of("give", "shards", "danger").contains(a[0]) ? null : List.of();
    }
}
