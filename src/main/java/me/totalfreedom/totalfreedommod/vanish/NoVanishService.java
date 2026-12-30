package me.totalfreedom.totalfreedommod.vanish;

import java.util.List;

import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.server.ServerListPingEvent;

import me.totalfreedom.api.vanish.IVanishService;

/**
 * Stands in while no plugin has registered an {@link IVanishService}: nobody is vanished.
 */
public final class NoVanishService implements IVanishService
{
    private final Server server;

    public NoVanishService(Server server)
    {
        this.server = server;
    }

    @Override
    public boolean isVanished(Player player)
    {
        return false;
    }

    @Override
    public boolean canSee(CommandSender viewer, Player target)
    {
        return true;
    }

    @Override
    public List<Player> visiblePlayersFor(CommandSender viewer)
    {
        return List.copyOf(server.getOnlinePlayers());
    }

    @Override
    public void filterServerPing(ServerListPingEvent event) {}
}
