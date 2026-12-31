package net.thewetty.beanbank;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Diamonds for beans, one way. The diamonds go into a vault in the bank file that only ops can look into. */
final class Diamonds implements Listener {

    private static final int SIZE = 54;

    private static final class Window implements InventoryHolder {
        final Inventory inv = Bukkit.createInventory(this, SIZE, Component.text("Diamond vault"));

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final BeanBankPlugin plugin;
    private final LandBook book;

    Diamonds(BeanBankPlugin plugin, LandBook book) {
        this.plugin = plugin;
        this.book = book;
    }

    // ---- /exchange -----------------------------------------------------

    void exchange(Player p, String[] args) {
        long each = Math.max(1, plugin.land().getLong("diamonds.beans-each"));
        long limit = Math.max(0, plugin.land().getLong("diamonds.daily-limit"));
        String day = plugin.day();
        long left = Math.max(0, limit - book.diamondsToday(p.getUniqueId(), day));
        int have = 0;
        ItemStack plain = new ItemStack(Material.DIAMOND);
        ItemStack[] slots = p.getInventory().getStorageContents();
        for (ItemStack s : slots) {
            have += s != null && s.isSimilar(plain) ? s.getAmount() : 0;
        }
        if (args.length == 0) {
            plugin.tell(p, "The bank gives " + plugin.money(each) + " for a diamond. You have " + have + " with you, and can trade in " + left + " more today.");
            plugin.tell(p, "Type /exchange <how many>, or /exchange all. The bank keeps the diamonds, so this can't be turned back.");
            return;
        }
        if (args.length != 1 || !args[0].matches("\\d{1,4}|(?i)all") || args[0].matches("0+")) {
            throw new Refused("Use: /exchange <how many diamonds>, or /exchange all");
        }
        if (p.isDead() || !BeanBankPlugin.plays(p)) {
            throw new Refused("You can only trade in diamonds in survival mode.");
        }
        if (left == 0) {
            throw new Refused("You traded in " + limit + " diamonds today, which is the most for one day. Come back tomorrow!");
        }
        long want = args[0].equalsIgnoreCase("all") ? Math.min(have, left) : Long.parseLong(args[0]);
        if (have == 0 || want > have) {
            throw new Refused(have == 0 ? "You have no diamonds with you." : "You only have " + have + " diamonds with you.");
        }
        if (want > left) {
            throw new Refused("You can trade in " + left + " more today.");
        }
        List<Integer> from = new ArrayList<>();
        List<ItemStack> take = new ArrayList<>();
        int todo = (int) want;
        for (int i = 0; i < slots.length && todo > 0; i++) {
            if (slots[i] != null && slots[i].isSimilar(plain)) {
                int n = Math.min(todo, slots[i].getAmount());
                from.add(i);
                take.add(new ItemStack(Material.DIAMOND, n));
                todo -= n;
            }
        }
        long beans = want * each;
        plugin.handover().exchange(p, from, take, List.of(), () -> {
            book.addDiamonds(p.getUniqueId(), day, want, beans, "Traded in");
            plugin.bank().adjust(Bank.account(p.getUniqueId()), beans, "DIAMONDS", "For " + want + (want == 1 ? " diamond" : " diamonds"));
        });
        plugin.getLogger().info("Diamonds: " + p.getName() + " traded in " + want + " for " + plugin.money(beans));
        plugin.tell(p, plugin.signed(beans) + " for " + want + (want == 1 ? " diamond" : " diamonds") + ". You have " + plugin.money(plugin.balance(p)) + ".");
        plugin.ding(p, "minecraft:entity.experience_orb.pickup", 1f);
    }

    // ---- /vault, for ops -----------------------------------------------

    void vault(CommandSender to, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> {
                if (to instanceof Player p) {
                    open(p);
                } else {
                    summary(to);
                }
            }
            case "info" -> summary(to);
            case "log" -> {
                plugin.tell(to, "What went in and out of the diamond vault:");
                DateTimeFormatter f = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.US).withZone(ZoneId.of("America/New_York"));
                for (LandBook.Swap s : book.swaps(25).reversed()) {
                    to.sendMessage(Component.text("  " + f.format(Instant.ofEpochMilli(s.at())) + "  ", NamedTextColor.DARK_GRAY)
                            .append(Component.text((s.diamonds() > 0 ? "+" : "") + s.diamonds() + " ", s.diamonds() > 0 ? NamedTextColor.GREEN : NamedTextColor.RED))
                            .append(Component.text(s.player() + ", " + s.note().toLowerCase(Locale.ROOT) + (s.beans() > 0 ? " for " + plugin.money(s.beans()) : ""), NamedTextColor.GRAY)));
                }
            }
            case "take" -> take(to, args);
            default -> plugin.tell(to, "/vault opens it, /vault info shows the economy, /vault log who traded in what, /vault take <how many> takes diamonds out.");
        }
    }

    private void take(CommandSender to, String[] args) {
        if (!(to instanceof Player p)) {
            throw new Refused("Only an op in the game can take diamonds out.");
        }
        if (args.length != 2 || !args[1].matches("\\d{1,4}") || Integer.parseInt(args[1]) < 1 || Integer.parseInt(args[1]) > 1728) {
            throw new Refused("Use: /vault take <1 to 1728>");
        }
        if (p.isDead()) {
            throw new Refused("Not right now.");
        }
        int n = Integer.parseInt(args[1]);
        if (n > book.diamondsInVault()) {
            throw new Refused("There are only " + BeanBankPlugin.number(book.diamondsInVault()) + " in the vault.");
        }
        List<ItemStack> give = new ArrayList<>();
        for (int left = n; left > 0; left -= 64) {
            give.add(new ItemStack(Material.DIAMOND, Math.min(64, left)));
        }
        UUID u = p.getUniqueId();
        plugin.handover().exchange(p, List.of(), List.of(), give, () -> book.addDiamonds(u, plugin.day(), -n, 0, "Taken out"));
        plugin.getLogger().info("Diamonds: " + p.getName() + " took " + n + " out of the vault");
        plugin.tell(p, "You took " + n + " diamonds out. It is written in /vault log.");
    }

    private void summary(CommandSender to) {
        long week = System.currentTimeMillis() - 7L * 86_400_000;
        plugin.tell(to, "In the vault: " + BeanBankPlugin.number(book.diamondsInVault()) + " diamonds, " + BeanBankPlugin.number(book.diamondsIn(week)) + " of them came in the last 7 days.");
        plugin.tell(to, "In the game: " + plugin.money(book.beansInGame()) + ". The last 7 days:");
        for (LandBook.Flow f : book.flows(week)) {
            to.sendMessage(Component.text("  " + (f.sum() > 0 ? "+" : "") + BeanBankPlugin.number(f.sum()), f.sum() > 0 ? NamedTextColor.GREEN : NamedTextColor.RED)
                    .append(Component.text("  " + label(f.kind()), NamedTextColor.GRAY)));
        }
    }

    private static String label(String kind) {
        return switch (kind) {
            case "START" -> "new players";
            case "EARN" -> "playing, joining and monsters";
            case "REWARD" -> "quests, bosses and advancements";
            case "DIAMONDS" -> "diamonds traded in";
            case "LAND" -> "land";
            case "HOME" -> "homes and trips";
            case "CLAN" -> "starting clans";
            case "ADMIN" -> "given or taken by ops";
            case "DONATE" -> "given to the pot";
            case "WAR" -> "stakes of a war that is still on";
            default -> kind.toLowerCase(Locale.ROOT);
        };
    }

    private void open(Player p) {
        Window w = new Window();
        long n = book.diamondsInVault();
        // Whole stacks of blocks first when it would not fit otherwise.
        long blocks = n > 45L * 64 ? Math.min(44L * 64, n / 9) : 0;
        long loose = n - blocks * 9;
        int slot = 0;
        for (; blocks > 0 && slot < 45; blocks -= 64) {
            w.inv.setItem(slot++, new ItemStack(Material.DIAMOND_BLOCK, (int) Math.min(64, blocks)));
        }
        for (; loose > 0 && slot < 45; loose -= 64) {
            w.inv.setItem(slot++, new ItemStack(Material.DIAMOND, (int) Math.min(64, loose)));
        }
        for (int i = 45; i < SIZE; i++) {
            w.inv.setItem(i, Trades.gap());
        }
        long week = System.currentTimeMillis() - 7L * 86_400_000;
        w.inv.setItem(47, Trades.button(Material.DIAMOND, BeanBankPlugin.number(n) + " diamonds", NamedTextColor.AQUA,
                BeanBankPlugin.number(book.diamondsIn(week)) + " came in the last 7 days", "/vault take <how many>"));
        w.inv.setItem(49, Trades.button(plugin.icon(), plugin.money(book.beansInGame()) + " in the game", NamedTextColor.GOLD,
                book.flows(week).stream().limit(8).map(f -> (f.sum() > 0 ? "+" : "") + BeanBankPlugin.number(f.sum()) + "  " + label(f.kind())).toArray(String[]::new)));
        w.inv.setItem(51, Trades.button(Material.WRITABLE_BOOK, "Most diamonds traded in", NamedTextColor.YELLOW,
                book.givers(8).stream().map(r -> r.name() + "  " + BeanBankPlugin.number(r.amount())).toArray(String[]::new)));
        p.openInventory(w.inv);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Window) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Window) {
            e.setCancelled(true);
        }
    }
}
