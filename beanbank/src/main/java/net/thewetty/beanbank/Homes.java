package net.thewetty.beanbank;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.thewetty.beanbank.LandBook.Home;
import net.thewetty.beanbank.LandBook.Plot;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;

/** One home for each player, on land where they may build, and paid trips back to it. */
final class Homes implements Listener {

    private final BeanBankPlugin plugin;
    private final LandBook book;
    private final Land land;
    private final Map<UUID, BukkitTask> leaving = new HashMap<>();

    Homes(BeanBankPlugin plugin, LandBook book, Land land) {
        this.plugin = plugin;
        this.book = book;
        this.land = land;
    }

    private long price(String key) {
        return Math.max(0, plugin.land().getLong("home." + key));
    }

    void command(Player p, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(java.util.Locale.ROOT);
        switch (sub) {
            case "" -> go(p);
            case "set" -> set(p);
            case "info" -> info(p);
            default -> plugin.tell(p, "/home takes you home for " + plugin.money(price("trip-price")) + ", /home set makes the spot you stand on your home, /home info tells where it is.");
        }
    }

    private void info(Player p) {
        Home h = book.home(p.getUniqueId());
        if (h == null) {
            plugin.tell(p, "You have no home yet. Stand on your land and type /home set. It costs " + plugin.money(price("first-price")) + " once, and "
                    + plugin.money(price("trip-price")) + " for each trip.");
            return;
        }
        plugin.tell(p, "Your home is at x " + (int) Math.floor(h.x()) + ", y " + (int) Math.floor(h.y()) + ", z " + (int) Math.floor(h.z())
                + (p.getWorld().getName().equals(h.world()) ? ", " + BeanBankPlugin.number(Math.round(p.getLocation().distance(h.at()))) + " blocks away" : ", in the Overworld")
                + ". A trip costs " + plugin.money(price("trip-price")) + ", moving it " + plugin.money(price("move-price")) + ".");
    }

    private void set(Player p) {
        UUID u = p.getUniqueId();
        Location at = p.getLocation();
        Plot plot = book.at(at);
        if (plot == null || plot.server() || !land.may(p, plot)) {
            throw new Refused("Stand on your own land, your clan's or a friend's who trusts you. /land shows how to get some.");
        }
        if (!BeanBankPlugin.plays(p) || p.isInsideVehicle() || !safe(at)) {
            throw new Refused("Stand on solid ground with room for your head, then try again.");
        }
        long cost = price(book.home(u) == null ? "first-price" : "move-price");
        if (cost > plugin.balance(p)) {
            throw new Refused("That costs " + plugin.money(cost) + " and you have " + plugin.money(plugin.balance(p)) + ".");
        }
        plugin.bank().change(() -> {
            if (cost > 0) {
                plugin.bank().adjust(Bank.account(u), -cost, "HOME", "A home at x " + at.getBlockX() + ", z " + at.getBlockZ());
            }
            book.setHome(u, Home.of(at));
        });
        plugin.tell(p, "This is your home now. /home brings you back from anywhere for " + plugin.money(price("trip-price")) + ". You have " + plugin.money(plugin.balance(p)) + " left.");
        plugin.ding(p, "minecraft:block.respawn_anchor.charge", 1.2f);
    }

    // ---- the trip ------------------------------------------------------

    private void check(Player p, Home h) {
        if (h == null) {
            throw new Refused("You have no home yet. Stand on your land and type /home set. It costs " + plugin.money(price("first-price")) + ".");
        }
        if (h.at() == null) {
            throw new Refused("Your home is in a world that is gone.");
        }
        Plot plot = book.at(h.at());
        if (plot == null || !land.may(p, plot)) {
            throw new Refused("Your home is not on land where you can build any more. Set a new one with /home set.");
        }
        if (plugin.wars().fighting(p)) {
            throw new Refused("You can't go home in the middle of a war.");
        }
        long cost = price("trip-price");
        if (cost > plugin.balance(p)) {
            throw new Refused("A trip home costs " + plugin.money(cost) + " and you have " + plugin.money(plugin.balance(p)) + ".");
        }
        if (!BeanBankPlugin.plays(p) || p.isDead()) {
            throw new Refused("This only works in survival mode.");
        }
        if (p.isInsideVehicle()) {
            throw new Refused("Get off what you are riding first.");
        }
    }

    private void go(Player asked) {
        Player p = Bukkit.getPlayer(asked.getUniqueId());
        Home h = book.home(p.getUniqueId());
        check(p, h);
        if (leaving.containsKey(p.getUniqueId())) {
            throw new Refused("You are already on your way. Stand still.");
        }
        int wait = Math.max(0, plugin.land().getInt("home.wait"));
        plugin.tell(asked, "Going home in " + wait + " seconds. Stand still.");
        Location start = p.getLocation();
        int[] left = {wait};
        leaving.put(p.getUniqueId(), Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.getWorld().equals(start.getWorld()) || p.getLocation().distanceSquared(start) > 0.6) {
                stop(p, "You moved, so you stay here. Nothing was paid.");
            } else if (left[0]-- > 0) {
                p.sendActionBar(Component.text("Home in " + (left[0] + 1), NamedTextColor.GOLD));
            } else {
                stop(p, null);
                leave(p);
            }
        }, 0L, 20L));
    }

    private void stop(Player p, String why) {
        BukkitTask t = leaving.remove(p.getUniqueId());
        if (t != null) {
            t.cancel();
            if (why != null) {
                plugin.tell(p, why);
            }
        }
    }

    private void leave(Player p) {
        Home h = book.home(p.getUniqueId());
        if (h == null || h.at() == null) {
            return;
        }
        travel(p, h.at(), ok -> {
            if (!ok) {
                plugin.tell(p, "Your home is blocked, so you stay here. Nothing was paid. Clear it, or set a new one.");
            }
        }, () -> {
            check(p, book.home(p.getUniqueId()));
            long cost = price("trip-price");
            if (cost > 0) {
                plugin.bank().adjust(Bank.account(p.getUniqueId()), -cost, "HOME", "Trips home");
            }
        }, () -> {
            long cost = price("trip-price");
            if (cost > 0) {
                plugin.bank().adjust(Bank.account(p.getUniqueId()), cost, "HOME", "A trip home that failed");
            }
        });
    }

    /** Loads the place, looks for a safe spot, runs "before", moves the player, and runs "undo" if that failed. */
    void travel(Player p, Location to, Consumer<Boolean> done, Runnable before, Runnable undo) {
        to.getWorld().getChunkAtAsync(to).thenAccept(chunk -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.isDead()) {
                return;
            }
            try {
                Location spot = near(to);
                if (spot == null) {
                    done.accept(false);
                    return;
                }
                before.run();
                p.teleportAsync(spot, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((ok, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    boolean there = error == null && Boolean.TRUE.equals(ok);
                    if (there) {
                        p.setFallDistance(0);
                        plugin.ding(p, "minecraft:entity.enderman.teleport", 1f);
                    } else {
                        undo.run();
                    }
                    done.accept(there);
                }));
            } catch (Refused e) {
                plugin.tell(p, e.getMessage());
            } catch (BankException e) {
                plugin.report(e);
                plugin.tell(p, "The bank has a problem right now. Nothing was changed.");
            }
        }));
    }

    private static Location near(Location at) {
        for (int up : new int[] {0, 1, 2, 3, -1, -2, 4, 5}) {
            Location l = at.clone().add(0, up, 0);
            if (up != 0) {
                l.setY(Math.floor(l.getY()));
            }
            if (safe(l)) {
                return l;
            }
        }
        return null;
    }

    /** Room for feet and head, something to stand on, and nothing that burns. */
    static boolean safe(Location l) {
        Block feet = l.getBlock();
        Block head = l.clone().add(0, 1, 0).getBlock();
        // Half blocks and carpets are where the feet are, not below them.
        boolean onPart = !feet.isPassable() && l.getY() - l.getBlockY() > 0.05 && feet.getBoundingBox().getMaxY() <= l.getY() + 0.05;
        Block below = feet.getRelative(0, -1, 0);
        return (feet.isPassable() || onPart) && head.isPassable() && (onPart || !below.isPassable() || below.getType() == org.bukkit.Material.WATER)
                && !hot(feet) && !hot(head) && !hot(below);
    }

    private static boolean hot(Block b) {
        return switch (b.getType()) {
            case LAVA, FIRE, SOUL_FIRE, MAGMA_BLOCK, CAMPFIRE, SOUL_CAMPFIRE, CACTUS, NETHER_PORTAL, END_PORTAL, POWDER_SNOW -> true;
            default -> false;
        };
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && e.getFinalDamage() > 0 && leaving.containsKey(p.getUniqueId())) {
            stop(p, "You were hurt, so you stay here. Nothing was paid.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stop(e.getPlayer(), null);
    }
}
