package net.thewetty.clanmap;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/** Reads the clans from BeanBank and the boss from BossNights. Either one may be missing or an older version. */
final class Others {

    record Boss(String id, String name, Location at, boolean risen, long startsAt) {

        /** For example "starts in 4:32". Empty once he is there. */
        String when() {
            long left = Math.ceilDiv(startsAt - System.currentTimeMillis(), 1000L);
            return risen ? "" : left > 0 ? "starts in " + left / 60 + ":" + String.format("%02d", left % 60) : "waiting for players";
        }
    }

    private final ClanMapPlugin plugin;
    private boolean clanTrouble;
    private boolean bossTrouble;

    Others(ClanMapPlugin plugin) {
        this.plugin = plugin;
    }

    /** The clan's number, or null for no clan. */
    Object clanOf(UUID player) {
        Plugin bank = Bukkit.getPluginManager().getPlugin("BeanBank");
        if (bank == null || !bank.isEnabled()) {
            return null;
        }
        try {
            Object store = call(bank, "bank");
            if (store == null) {
                return null;
            }
            Method m = store.getClass().getDeclaredMethod("clanOf", UUID.class);
            m.setAccessible(true);
            Object clan = m.invoke(store, player);
            return clan == null ? null : call(clan, "id");
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!clanTrouble) {
                clanTrouble = true;
                plugin.getLogger().log(Level.WARNING, "Can't read the clans from BeanBank, so clanmates are not on the map", e);
            }
            return null;
        }
    }

    Boss boss() {
        Plugin nights = Bukkit.getPluginManager().getPlugin("BossNights");
        if (nights == null || !nights.isEnabled()) {
            return null;
        }
        try {
            if (!(call(nights, "bossOnMap") instanceof Map<?, ?> m) || !(m.get("location") instanceof Location at)
                    || !at.isWorldLoaded()) {
                return null;
            }
            return new Boss(String.valueOf(m.get("id")), String.valueOf(m.get("name")), at.clone(),
                    !"announced".equals(m.get("state")) && !"countdown".equals(m.get("state")),
                    m.get("startsAt") instanceof Number n ? n.longValue() : 0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!bossTrouble) {
                bossTrouble = true;
                plugin.getLogger().log(Level.WARNING, "Can't read the boss from BossNights (it needs 1.1.0 or newer), so it is not on the map: " + e);
            }
            return null;
        }
    }

    private static Object call(Object on, String name) throws ReflectiveOperationException {
        Method m = on.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(on);
    }
}
