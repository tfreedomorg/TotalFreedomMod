package me.totalfreedom.api.world;

import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * A world TFM creates and manages itself.
 */
public interface ICustomWorld
{
    String getName();

    String getDisplayName();

    /**
     * Generates the world on first use, so call it on the main thread.
     *
     * @return The Bukkit world, or {@code null} if it couldn't be loaded.
     */
    World getWorld();

    /**
     * Teleports {@code player} to this world's spawn. Does nothing if they aren't allowed in.
     */
    void sendToWorld(Player player);

    /**
     * @return Whether {@code player} may enter this world, by permission or as a guest.
     */
    boolean canAccessWorld(Player player);

    WorldWeather getWeatherMode();

    WorldTime getTimeOfDay();
}
