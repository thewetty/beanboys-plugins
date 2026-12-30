package net.thewetty.beanbank;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * Moves items between a player's inventory and the bank so that a crash can neither lose nor double them.
 *
 * <p>The player's file is saved as it is. One database transaction books the change together with what the player gives
 * and gets. Then the inventory is changed and saved together with a mark. If the server dies after the booking, a file
 * without the mark gets the change on joining, and a file with it does not get it twice.
 */
final class Handover implements Listener {

    /** How many handovers a player's file remembers at least. */
    private static final int MARKS = 64;

    private final BeanBankPlugin plugin;
    private final NamespacedKey marks;
    /** Tests replace this to stop the server between two steps. */
    static Consumer<String> step = s -> {};

    Handover(BeanBankPlugin plugin) {
        this.plugin = plugin;
        this.marks = new NamespacedKey(plugin, "trades");
    }

    /** Takes one slot and gives items for one player, together with whatever the booking changes. */
    void exchange(Player p, List<Integer> slots, List<ItemStack> take, List<ItemStack> give, Runnable booking) {
        if (after(p, slots, take, give) == null) {
            throw new Refused("You have no room for that. Empty a slot first.");
        }
        Bank.Delivery d = new Bank.Delivery(UUID.randomUUID().toString(), p.getUniqueId(), slots,
                ItemStack.serializeItemsAsBytes(take), ItemStack.serializeItemsAsBytes(give));
        save(p);
        step.accept("saved");
        Bank bank = plugin.bank();
        try {
            bank.change(() -> {
                booking.run();
                bank.openDelivery(d);
            });
        } catch (BankException e) {
            // The disk may have failed after the change was already in. Only the file knows.
            if (!bank.deliveryExists(d.id())) {
                throw e;
            }
        }
        step.accept("booked");
        deliver(p, d);
        step.accept("done");
    }

    /** The player's 36 slots after giving and getting, or null when it does not fit. */
    ItemStack[] after(Player p, List<Integer> slots, List<ItemStack> take, List<ItemStack> give) {
        ItemStack[] now = p.getInventory().getStorageContents();
        for (int i = 0; i < now.length; i++) {
            now[i] = now[i] == null ? null : now[i].clone();
        }
        for (int i = 0; i < take.size(); i++) {
            if (!remove(now, slots.get(i), take.get(i))) {
                // Only possible when the player's file was replaced by an older one.
                plugin.getLogger().severe("Handover recovery: " + p.getName() + " no longer has "
                        + take.get(i).getAmount() + " " + take.get(i).getType().getKey() + ", which they had already traded away.");
            }
        }
        Inventory box = Bukkit.createInventory(null, 36);
        box.setMaxStackSize(99);
        box.setContents(now);
        if (!box.addItem(give.stream().map(ItemStack::clone).toArray(ItemStack[]::new)).isEmpty()) {
            return null;
        }
        return box.getContents();
    }

    private static boolean remove(ItemStack[] from, int slot, ItemStack item) {
        if (slot < from.length && item.equals(from[slot])) {
            from[slot] = null;
            return true;
        }
        int left = item.getAmount();
        for (int i = 0; i < from.length && left > 0; i++) {
            if (from[i] != null && from[i].isSimilar(item)) {
                int n = Math.min(left, from[i].getAmount());
                left -= n;
                if (n == from[i].getAmount()) {
                    from[i] = null;
                } else {
                    from[i].setAmount(from[i].getAmount() - n);
                }
            }
        }
        return left == 0;
    }

    /** Puts one booked trade into the player's inventory and file. False when there is no room yet. */
    boolean deliver(Player p, Bank.Delivery d) {
        try {
            List<String> done = p.getPersistentDataContainer().getOrDefault(marks, PersistentDataType.LIST.strings(), List.of());
            if (!done.contains(d.id())) {
                ItemStack[] next = after(p, d.slots(), List.of(ItemStack.deserializeItemsFromBytes(d.take())),
                        List.of(ItemStack.deserializeItemsFromBytes(d.give())));
                if (next == null) {
                    return false;
                }
                p.getInventory().setStorageContents(next);
                List<String> more = new ArrayList<>(done);
                more.add(d.id());
                // Marks of handovers that are still open in the database must stay, however many there are:
                // without its mark an open one would be done a second time on joining.
                List<String> open = plugin.bank().openDeliveries(p.getUniqueId()).stream().map(Bank.Delivery::id).toList();
                int recent = more.size() - MARKS;
                p.getPersistentDataContainer().set(marks, PersistentDataType.LIST.strings(),
                        IntStream.range(0, more.size()).filter(i -> i >= recent || open.contains(more.get(i))).mapToObj(more::get).toList());
                save(p);
                // It stays open in the database until the next join shows that the mark is really in the file.
            }
            return true;
        } catch (RuntimeException e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Handover " + d.id() + " could not be handed over to " + p.getName()
                    + ". It is tried again when they join.", e);
            plugin.getServer().getScheduler().runTask(plugin, () -> p.kick(Component.text("Please join again to get your items.")));
            return true;
        }
    }

    /** Finishes trades that were booked before a crash. */
    void recover(Player p, boolean tellIfNothing) {
        List<Bank.Delivery> waiting = plugin.bank().openDeliveries(p.getUniqueId());
        List<String> done = p.getPersistentDataContainer().getOrDefault(marks, PersistentDataType.LIST.strings(), List.of());
        int late = 0;
        for (Bank.Delivery d : waiting) {
            if (done.contains(d.id())) {
                if (!tellIfNothing) {
                    // Just joined, so the mark came from the file: this one is safe on the disk.
                    plugin.bank().closeDelivery(d.id());
                }
                continue;
            }
            if (p.isDead()) {
                return; // Items given now would be gone. onRespawn comes back here.
            }
            if (!deliver(p, d)) {
                plugin.tell(p, "Items are waiting for you. Make room, then type /trade claim.");
                return;
            }
            plugin.getLogger().info("Handover " + d.id() + " was finished for " + p.getName() + " after an interruption.");
            late++;
        }
        if (late > 0) {
            plugin.tell(p, "Items that were waiting for you have been handed over.");
        } else if (tellIfNothing) {
            plugin.tell(p, "Nothing is waiting for you.");
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (e.getPlayer().isOnline() && !e.getPlayer().isDead()) {
                try {
                    if (plugin.bank().openDeliveries(e.getPlayer().getUniqueId()).size() > 0) {
                        recoverQuietly(e.getPlayer());
                    }
                } catch (BankException x) {
                    plugin.report(x);
                }
            }
        });
    }

    private void recoverQuietly(Player p) {
        List<String> done = p.getPersistentDataContainer().getOrDefault(marks, PersistentDataType.LIST.strings(), List.of());
        if (plugin.bank().openDeliveries(p.getUniqueId()).stream().anyMatch(d -> !done.contains(d.id()))) {
            recover(p, true);
        }
    }

    // ---- files ---------------------------------------------------------

    /** Writes the player's file and waits until it is on the disk. */
    void save(Player p) {
        p.saveData();
        Path world = Bukkit.getWorldContainer().toPath().resolve(Bukkit.getWorlds().getFirst().getName());
        for (String dir : List.of("players/data", "playerdata")) {
            Path file = world.resolve(dir).resolve(p.getUniqueId() + ".dat");
            if (Files.exists(file)) {
                try (FileChannel f = FileChannel.open(file, StandardOpenOption.WRITE); FileChannel d = FileChannel.open(file.getParent())) {
                    f.force(true);
                    d.force(true);
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not make sure that " + file + " is on the disk: " + e);
                }
            }
        }
    }
}
