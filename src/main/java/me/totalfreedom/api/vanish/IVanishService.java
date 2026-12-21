package me.totalfreedom.api.vanish;

import java.util.List;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.server.ServerListPingEvent;

import net.kyori.adventure.text.Component;

/**
 * Vanish state as TFM reads it. The real one comes from another plugin, which registers it with
 * Bukkit's ServicesManager; until one does, nobody is vanished.
 */
public interface IVanishService
{
    boolean isVanished(Player player);

    /**
     * Whether {@code viewer} is allowed to know {@code target} is online. Console and other
     * non-player senders always can, as can a vanished player looking at themselves.
     */
    boolean canSee(CommandSender viewer, Player target);

    List<Player> visiblePlayersFor(CommandSender viewer);

    /**
     * @return What the tab list shows in front of {@code player}'s name, such as a vanish marker.
     */
    default Component tabListTag(Player player)
    {
        return Component.empty();
    }

    /**
     * Removes vanished players from the server list ping sample and count.
     */
    void filterServerPing(ServerListPingEvent event);
}
