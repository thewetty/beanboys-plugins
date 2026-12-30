package net.thewetty.communityquests;

import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Counts villager trades. Shift-clicking a trade several times over counts each one. */
record TradeListener(CommunityQuestsPlugin plugin) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent e) {
        plugin.count(e.getPlayer(), Quest.Type.TRADE, e.getTrade().getResult().getType().name(), 1);
    }
}
