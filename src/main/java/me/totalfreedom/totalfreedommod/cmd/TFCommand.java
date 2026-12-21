package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.FCommand;
import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.PluginProvider;
import me.totalfreedom.totalfreedommod.player.PlayerData;

/**
 * Base class for TFM's own commands. Adds the implementation types that {@link FCommand} leaves out
 * because other plugins build on it.
 */
public abstract class TFCommand extends FCommand
{
    @Override
    protected FreedomPlugin plugin()
    {
        return PluginProvider.get();
    }

    protected PlayerData getData(final Player player)
    {
        return plugin().players().getData(player);
    }
}
