package me.totalfreedom.totalfreedommod;

import org.bukkit.Server;
import org.bukkit.event.Listener;

import me.totalfreedom.api.service.Service;

/**
 * Base class for TFM's services: components with a start/stop lifecycle that also listen for events.
 */
public abstract class FreedomService implements Service, Listener
{
    protected final FreedomPlugin plugin;
    protected final Server server;

    public FreedomService(final FreedomPlugin plugin)
    {
        this.plugin = plugin;
        this.server = plugin.getServer();
    }
}
