package me.totalfreedom.totalfreedommod.afk;

import org.bukkit.entity.Player;

import me.totalfreedom.api.afk.IAfkService;

/**
 * Stands in while no plugin has registered an {@link IAfkService}: nobody is AFK.
 */
public final class NoAfkService implements IAfkService
{
    @Override
    public boolean isAfk(Player player)
    {
        return false;
    }
}
