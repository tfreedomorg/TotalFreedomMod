package me.totalfreedom.totalfreedommod.shop.items;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class PortalStick
{
    public static final ShopItem ITEM = new ShopItem(
            "portalstick",
            "Portal Stick",
            1200,
            Material.STICK,
            "/portalstick",
            "Right-click once to mark a spot, then again to return",
            ShopItem.Type.ABILITY);

    private static final int PARTICLE_INTERVAL_TICKS = 5;

    private final Map<UUID, Location> returnPoints = new HashMap<>();
    private int particleTicks;

    public UseResult use(Player player)
    {
        final UUID playerId = player.getUniqueId();
        final Location returnPoint = returnPoints.get(playerId);
        if (returnPoint == null)
        {
            final Location location = player.getLocation().clone();
            if (!isSafe(location))
                return UseResult.INVALID_POINT;

            returnPoints.put(playerId, location);
            showMarker(player, location);
            player.playSound(location, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.4f);
            return UseResult.MARKED;
        }

        if (!isSafe(returnPoint))
            return UseResult.INVALID_POINT;

        player.spawnParticle(Particle.PORTAL, player.getLocation(), 24, 0.35, 0.6, 0.35, 0.05);
        if (!player.teleport(returnPoint))
            return UseResult.TELEPORT_FAILED;

        returnPoints.remove(playerId);
        showMarker(player, returnPoint);
        player.playSound(returnPoint, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.0f);
        return UseResult.RETURNED;
    }

    public void tick()
    {
        if (++particleTicks < PARTICLE_INTERVAL_TICKS)
            return;
        particleTicks = 0;

        final Iterator<Map.Entry<UUID, Location>> iterator = returnPoints.entrySet().iterator();
        while (iterator.hasNext())
        {
            final Map.Entry<UUID, Location> entry = iterator.next();
            final Player player = Bukkit.getPlayer(entry.getKey());
            final Location location = entry.getValue();
            if (player == null || !player.isOnline() || location.getWorld() == null)
            {
                iterator.remove();
                continue;
            }

            if (player.getWorld().equals(location.getWorld()))
                showMarker(player, location);
        }
    }

    public void clear(Player player)
    {
        returnPoints.remove(player.getUniqueId());
    }

    public void clearAll()
    {
        returnPoints.clear();
    }

    public enum UseResult
    {
        MARKED,
        RETURNED,
        INVALID_POINT,
        TELEPORT_FAILED
    }

    private void showMarker(Player player, Location location)
    {
        for (double height = 0.2; height <= 1.8; height += 0.4)
            player.spawnParticle(Particle.END_ROD, location.clone().add(0, height, 0), 1, 0.08, 0.05, 0.08, 0);
    }

    private boolean isSafe(Location location)
    {
        final World world = location.getWorld();
        if (world == null)
            return false;

        final int x = location.getBlockX();
        final int y = location.getBlockY();
        final int z = location.getBlockZ();
        return y >= world.getMinHeight()
                && y + 1 < world.getMaxHeight()
                && world.getBlockAt(x, y, z).isPassable()
                && world.getBlockAt(x, y + 1, z).isPassable();
    }
}
