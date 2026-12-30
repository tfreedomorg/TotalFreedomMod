package me.totalfreedom.api.afk;

import org.bukkit.entity.Player;

/**
 * AFK state as TFM reads it. The real one comes from another plugin, which registers it with
 * Bukkit's ServicesManager; until one does, nobody is AFK.
 */
public interface IAfkService
{
    boolean isAfk(Player player);
}
