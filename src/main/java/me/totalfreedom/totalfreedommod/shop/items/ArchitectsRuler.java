package me.totalfreedom.totalfreedommod.shop.items;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class ArchitectsRuler
{
    public static final ShopItem ITEM = new ShopItem(
            "architectsruler",
            "Architect's Ruler",
            250,
            Material.COMPASS,
            "/architectsruler",
            "Right-click two blocks to measure the distance between them",
            ShopItem.Type.ABILITY);

    private static final long DISPLAY_DURATION_NANOS = 5_000_000_000L;
    private static final int UPDATE_INTERVAL_TICKS = 5;
    private static final int MAX_LINE_PARTICLES = 80;

    private final Map<UUID, Location> firstPoints = new HashMap<>();
    private final Map<UUID, Measurement> measurements = new HashMap<>();
    private int updateTicks;

    public SelectionResult select(final Player player, final Location blockLocation)
    {
        final UUID playerId = player.getUniqueId();
        final Location point = blockLocation.clone().add(0.5, 0.5, 0.5);
        final Location firstPoint = firstPoints.remove(playerId);
        if (firstPoint == null || !firstPoint.getWorld().equals(point.getWorld()))
        {
            firstPoints.put(playerId, point);
            measurements.remove(playerId);
            player.sendActionBar(Component.text("First point marked. Select another block.", NamedTextColor.AQUA));
            return SelectionResult.FIRST_POINT;
        }

        final double distance = firstPoint.distance(point);
        final Measurement measurement = new Measurement(
                firstPoint,
                point,
                distance,
                System.nanoTime() + DISPLAY_DURATION_NANOS);
        measurements.put(playerId, measurement);
        player.sendActionBar(formatDistance(distance));
        drawLine(player, measurement);
        return SelectionResult.MEASURED;
    }

    public void tick()
    {
        if (++updateTicks < UPDATE_INTERVAL_TICKS)
            return;
        updateTicks = 0;

        final long now = System.nanoTime();
        final Iterator<Map.Entry<UUID, Measurement>> iterator = measurements.entrySet().iterator();
        while (iterator.hasNext())
        {
            final Map.Entry<UUID, Measurement> entry = iterator.next();
            final Player player = Bukkit.getPlayer(entry.getKey());
            final Measurement measurement = entry.getValue();
            if (player == null || !player.isOnline())
            {
                iterator.remove();
                continue;
            }
            if (measurement.expiresAtNanos() <= now)
            {
                iterator.remove();
                continue;
            }

            player.sendActionBar(formatDistance(measurement.distance()));
            if (player.getWorld().equals(measurement.firstPoint().getWorld()))
                drawLine(player, measurement);
        }
    }

    public void clear(final Player player)
    {
        final UUID playerId = player.getUniqueId();
        firstPoints.remove(playerId);
        measurements.remove(playerId);
    }

    public void clearAll()
    {
        firstPoints.clear();
        measurements.clear();
    }

    private void drawLine(final Player player, final Measurement measurement)
    {
        final Location firstPoint = measurement.firstPoint();
        final Location secondPoint = measurement.secondPoint();
        final int particleCount = Math.min(MAX_LINE_PARTICLES,
                Math.max(1, (int)Math.ceil(measurement.distance() * 2)));

        for (int index = 0; index <= particleCount; index++)
        {
            final double progress = index / (double)particleCount;
            final Location particleLocation = firstPoint.clone().add(
                    (secondPoint.getX() - firstPoint.getX()) * progress,
                    (secondPoint.getY() - firstPoint.getY()) * progress,
                    (secondPoint.getZ() - firstPoint.getZ()) * progress);
            player.spawnParticle(Particle.END_ROD, particleLocation, 1, 0, 0, 0, 0);
        }
    }

    private Component formatDistance(final double distance)
    {
        return Component.text(String.format(Locale.ROOT, "Distance: %.2f blocks", distance), NamedTextColor.AQUA);
    }

    public enum SelectionResult
    {
        FIRST_POINT,
        MEASURED
    }

    private record Measurement(Location firstPoint, Location secondPoint, double distance, long expiresAtNanos)
    {
    }
}
