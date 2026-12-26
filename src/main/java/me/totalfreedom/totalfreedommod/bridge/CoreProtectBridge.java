package me.totalfreedom.totalfreedommod.bridge;

import me.totalfreedom.totalfreedommod.FreedomPlugin;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;

import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.util.FLog;

public class CoreProtectBridge extends FreedomService
{
    private static final int ROLLBACK_TIME = 2592000;
    private CoreProtectAPI coreProtectAPI;
    private final Set<String> pendingRollbacks = new HashSet<>();

    public CoreProtectBridge(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        coreProtectAPI = findCoreProtectAPI();

        if (coreProtectAPI != null)
        {
            FLog.info("CoreProtect integration enabled.");
        }
    }

    @Override
    public void onStop()
    {
        coreProtectAPI = null;
    }

    public boolean isEnabled()
    {
        return getCoreProtectAPI() != null;
    }

    public boolean rollback(String username)
    {
        CoreProtectAPI api = getCoreProtectAPI();

        if (api == null)
        {
            return false;
        }

        server.getScheduler().runTaskAsynchronously(plugin, () ->
        {
            try
            {
                api.performRollback(
                        ROLLBACK_TIME,
                        Collections.singletonList(username),
                        null,
                        null,
                        null,
                        null,
                        0,
                        null);
            }
            catch (Exception ex)
            {
                FLog.error("Failed to execute rollback for {}", username, ex);
            }
        });

        return true;
    }

    public boolean rollbackAfterDisconnect(String username)
    {
        if (getCoreProtectAPI() == null)
        {
            return false;
        }

        if (server.getPlayer(username) == null)
        {
            return rollback(username);
        }

        pendingRollbacks.add(username.toLowerCase(Locale.ROOT));
        return true;
    }

    @EventHandler
    public void rollbackAfterQuit(PlayerQuitEvent event)
    {
        final String username = event.getPlayer().getName();

        if (pendingRollbacks.remove(username.toLowerCase(Locale.ROOT)))
        {
            server.getScheduler().runTaskLater(plugin, () -> rollback(username), 1L);
        }
    }

    public boolean restore(String username)
    {
        CoreProtectAPI api = getCoreProtectAPI();

        if (api == null)
        {
            return false;
        }

        server.getScheduler().runTaskAsynchronously(plugin, () ->
        {
            try
            {
                api.performRestore(
                        ROLLBACK_TIME,
                        Collections.singletonList(username),
                        null,
                        null,
                        null,
                        null,
                        0,
                        null);
            }
            catch (Exception ex)
            {
                FLog.error("Failed to execute restore for {}", username, ex);
            }
        });

        return true;
    }

    private CoreProtectAPI getCoreProtectAPI()
    {
        if (coreProtectAPI != null && coreProtectAPI.isEnabled())
        {
            return coreProtectAPI;
        }

        coreProtectAPI = findCoreProtectAPI();
        return coreProtectAPI;
    }

    private CoreProtectAPI findCoreProtectAPI()
    {
        try
        {
            Plugin coreProtectPlugin = server.getPluginManager().getPlugin("CoreProtect");

            if (!(coreProtectPlugin instanceof CoreProtect coreProtect) || !coreProtect.isEnabled())
            {
                return null;
            }

            CoreProtectAPI api = coreProtect.getAPI();

            if (api == null || !api.isEnabled())
            {
                return null;
            }

            return api;
        }
        catch (Exception ex)
        {
            FLog.error("Failed to find CoreProtect API", ex);
            return null;
        }
    }
}
