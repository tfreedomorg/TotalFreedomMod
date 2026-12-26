package me.totalfreedom.totalfreedommod.shop.items;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.Vector;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class PortalGun
{
    public static final ShopItem ITEM = new ShopItem(
            "portalstick",
            "Portal Gun",
            5000,
            Material.DIAMOND_HORSE_ARMOR,
            "/portalgun",
            "Left-click: first portal\nRight-click: second portal\nQ: remove portals",
            ShopItem.Type.ABILITY);

    private static final int PARTICLE_INTERVAL_TICKS = 1;
    private static final int PARTICLES_PER_PORTAL = 40;
    private static final double PORTAL_HALF_WIDTH = 0.8;
    private static final double PORTAL_HALF_HEIGHT = 1.35;
    private static final int PORTAL_SNAP_RADIUS = 2;
    private static final int PORTAL_SNAP_HORIZONTAL_STEPS_PER_BLOCK = 2;
    private static final double PLAYER_CENTER_HEIGHT = 0.9;
    private static final double PLAYER_HEIGHT = 1.8;
    private static final double PLAYER_HALF_WIDTH = 0.3;
    private static final double PORTAL_TRIGGER_DISTANCE = 0.45;
    private static final double EXIT_CLEARANCE_STEP = 0.25;
    private static final int EXIT_CLEARANCE_ATTEMPTS = 8;
    private static final double MIN_EXIT_SPEED = 0.2;
    private static final double FLOOR_EXIT_FORWARD_MULTIPLIER = 2.0;
    private static final double FLOOR_EXIT_UPWARD_BOOST = 0.3;
    private static final Vector UP = new Vector(0, 1, 0);
    private static final Set<String> WHITE_SURFACE_MATERIALS = Set.of(
            "BONE_BLOCK",
            "CALCITE",
            "CHISELED_QUARTZ_BLOCK",
            "QUARTZ_BLOCK",
            "QUARTZ_BRICKS",
            "QUARTZ_PILLAR",
            "QUARTZ_SLAB",
            "QUARTZ_STAIRS",
            "SMOOTH_QUARTZ",
            "SMOOTH_QUARTZ_SLAB",
            "SMOOTH_QUARTZ_STAIRS",
            "SNOW",
            "SNOW_BLOCK");

    private final FreedomPlugin plugin;
    private final Map<UUID, Portals> portals = new HashMap<>();
    private final Map<UUID, Shot> shots = new HashMap<>();
    private final Map<UUID, PortalGunColorTheme> colorThemes = new HashMap<>();
    private final Set<UUID> teleporting = new HashSet<>();
    private int particleTicks;

    public PortalGun(FreedomPlugin plugin)
    {
        this.plugin = plugin;
    }

    public Optional<Snowball> shoot(Player player, PortalColor color, Mode mode)
    {
        final Snowball snowball = player.launchProjectile(Snowball.class);
        if (!snowball.isValid())
            return Optional.empty();

        shots.put(snowball.getUniqueId(), new Shot(
                player.getUniqueId(),
                color,
                mode));
        return Optional.of(snowball);
    }

    public void showIndicators(Player owner)
    {
        final Portals pair = portals.get(owner.getUniqueId());
        final boolean blueActive = pair != null && pair.blue() != null;
        final boolean orangeActive = pair != null && pair.orange() != null;
        final PortalGunColorTheme theme =
                colorThemes.getOrDefault(owner.getUniqueId(), PortalGunColorTheme.DEFAULT);
        final TextColor inactive = NamedTextColor.WHITE;
        final Component indicators = Component.text(
                        "■",
                        blueActive ? TextColor.color(theme.firstColorRgb()) : inactive)
                .append(Component.space())
                .append(Component.text(
                        "■",
                        orangeActive ? TextColor.color(theme.secondColorRgb()) : inactive));
        owner.sendActionBar(indicators);
    }

    public void setColorTheme(Player owner, PortalGunColorTheme theme)
    {
        colorThemes.put(owner.getUniqueId(), theme);
    }

    public boolean impact(ProjectileHitEvent event)
    {
        if (!(event.getEntity() instanceof Snowball snowball))
            return false;

        final Shot shot = shots.remove(snowball.getUniqueId());
        if (shot == null)
            return false;

        final Player owner = Bukkit.getPlayer(shot.ownerId());
        final Block block = event.getHitBlock();
        final BlockFace face = event.getHitBlockFace();
        if (owner == null || block == null || face == null || !block.getType().isSolid())
        {
            if (owner != null)
                plugin.messages().send(owner, "<yellow>Portals can only be placed on solid surfaces.");
            return true;
        }

        if (shot.mode() == Mode.RESTRICTIVE && !isWhiteSurface(block))
        {
            plugin.messages().send(owner, "<yellow>Restrictive mode only allows portals on white surfaces.");
            return true;
        }

        final Optional<Portal> placement = findPortalPlacement(
                block, face, owner.getLocation().getDirection(), shot.mode());
        if (placement.isEmpty())
        {
            plugin.messages().send(owner, "<yellow>There is no nearby surface with enough room for a portal.");
            return true;
        }
        final Portal portal = placement.get();

        final Portals current = portals.getOrDefault(shot.ownerId(), new Portals(null, null));
        portals.put(shot.ownerId(), switch (shot.color())
        {
            case BLUE -> new Portals(portal, current.orange());
            case ORANGE -> new Portals(current.blue(), portal);
        });

        owner.playSound(portal.center(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f,
                shot.color() == PortalColor.BLUE ? 1.4f : 0.8f);
        return true;
    }

    public void onPlayerMove(PlayerMoveEvent event)
    {
        final Player player = event.getPlayer();
        final Portals pair = portals.get(player.getUniqueId());
        if (pair == null || pair.blue() == null || pair.orange() == null
                || event.getTo() == null || teleporting.contains(player.getUniqueId()))
            return;

        if (!crossedPortal(player, event.getFrom(), event.getTo(), pair.blue(), pair.orange()))
            crossedPortal(player, event.getFrom(), event.getTo(), pair.orange(), pair.blue());
    }

    public void tick()
    {
        if (++particleTicks < PARTICLE_INTERVAL_TICKS)
            return;
        particleTicks = 0;

        final Iterator<Map.Entry<UUID, Portals>> iterator = portals.entrySet().iterator();
        while (iterator.hasNext())
        {
            final Map.Entry<UUID, Portals> entry = iterator.next();
            final Player owner = Bukkit.getPlayer(entry.getKey());
            if (owner == null || !owner.isOnline())
            {
                iterator.remove();
                continue;
            }

            final World ownerWorld = owner.getWorld();
            final Portal blue = entry.getValue().blue();
            final Portal orange = entry.getValue().orange();
            final PortalGunColorTheme theme =
                    colorThemes.getOrDefault(entry.getKey(), PortalGunColorTheme.DEFAULT);
            if (blue != null && ownerWorld.equals(blue.center().getWorld()))
                showPortal(owner, blue, theme.firstColor());
            if (orange != null && ownerWorld.equals(orange.center().getWorld()))
                showPortal(owner, orange, theme.secondColor());
        }
    }

    public void clear(Player player)
    {
        final UUID playerId = player.getUniqueId();
        portals.remove(playerId);
        colorThemes.remove(playerId);
        teleporting.remove(playerId);
        shots.entrySet().removeIf(entry ->
        {
            if (!entry.getValue().ownerId().equals(playerId))
                return false;

            removeProjectile(entry.getKey());
            return true;
        });
    }

    public boolean hasActivePortals(Player player)
    {
        final Portals pair = portals.get(player.getUniqueId());
        return pair != null && (pair.blue() != null || pair.orange() != null);
    }

    public void clearAll()
    {
        portals.clear();
        colorThemes.clear();
        shots.keySet().forEach(PortalGun::removeProjectile);
        shots.clear();
        teleporting.clear();
    }

    private static void removeProjectile(UUID projectileId)
    {
        Optional.ofNullable(Bukkit.getEntity(projectileId))
                .ifPresent(entity -> entity.remove());
    }

    private static boolean isWhiteSurface(Block block)
    {
        final String material = block.getType().name();
        return material.startsWith("WHITE_") || WHITE_SURFACE_MATERIALS.contains(material);
    }

    private static Portal createPortal(Block block, BlockFace face, Vector facing)
    {
        final Vector normal = face.getDirection().normalize();
        final Vector up;
        if (Math.abs(normal.getY()) > 0.5)
        {
            up = facing.clone().setY(0);
            if (up.lengthSquared() < 0.001)
                up.setZ(1);
            up.normalize();
        }
        else
        {
            up = UP.clone();
        }

        final Location center = block.getLocation().add(0.5, 0.5, 0.5)
                .add(normal.clone().multiply(0.501));
        return new Portal(center, normal, up);
    }

    private static Optional<Portal> findPortalPlacement(
            Block block, BlockFace face, Vector facing, Mode mode)
    {
        final Portal initial = createPortal(block, face, facing);
        final Vector right = right(initial);
        for (int distance = 0; distance <= PORTAL_SNAP_RADIUS * PORTAL_SNAP_HORIZONTAL_STEPS_PER_BLOCK; distance++)
        {
            for (int horizontalSteps = -PORTAL_SNAP_RADIUS * PORTAL_SNAP_HORIZONTAL_STEPS_PER_BLOCK;
                    horizontalSteps <= PORTAL_SNAP_RADIUS * PORTAL_SNAP_HORIZONTAL_STEPS_PER_BLOCK;
                    horizontalSteps++)
            {
                final double horizontalOffset =
                        horizontalSteps / (double) PORTAL_SNAP_HORIZONTAL_STEPS_PER_BLOCK;
                for (int verticalSteps = -PORTAL_SNAP_RADIUS; verticalSteps <= PORTAL_SNAP_RADIUS; verticalSteps++)
                {
                    if (Math.abs(horizontalSteps)
                            + Math.abs(verticalSteps) * PORTAL_SNAP_HORIZONTAL_STEPS_PER_BLOCK != distance)
                        continue;

                    final Location center = initial.center().clone()
                            .add(right.clone().multiply(horizontalOffset))
                            .add(initial.up().clone().multiply(verticalSteps));
                    final Portal candidate = new Portal(center, initial.normal(), initial.up());
                    if (hasSupportingSurface(candidate, mode) && hasRoomInFront(candidate))
                        return Optional.of(candidate);
                }
            }
        }

        return Optional.empty();
    }

    private static boolean hasSupportingSurface(Portal portal, Mode mode)
    {
        final World world = portal.center().getWorld();
        if (world == null)
            return false;

        final Vector right = right(portal);
        for (int side = -1; side <= 1; side++)
        {
            for (int height = -1; height <= 1; height++)
            {
                final Location sample = portal.center().clone()
                        .add(right.clone().multiply(side * PORTAL_HALF_WIDTH * 0.85))
                        .add(portal.up().clone().multiply(height * PORTAL_HALF_HEIGHT * 0.8))
                        .subtract(portal.normal().clone().multiply(0.501));
                final Block support = world.getBlockAt(sample);
                if (!support.getType().isSolid()
                        || mode == Mode.RESTRICTIVE && !isWhiteSurface(support))
                    return false;
            }
        }

        return true;
    }

    private static boolean hasRoomInFront(Portal portal)
    {
        final World world = portal.center().getWorld();
        if (world == null)
            return false;

        final Vector right = right(portal);
        final Location center = portal.center();
        for (int side = -1; side <= 1; side++)
        {
            for (int height = -1; height <= 1; height++)
            {
                final Location sample = center.clone()
                        .add(right.clone().multiply(side * PORTAL_HALF_WIDTH * 0.85))
                        .add(portal.up().clone().multiply(height * PORTAL_HALF_HEIGHT * 0.8))
                        .add(portal.normal().clone().multiply(0.5));
                if (!world.getBlockAt(sample).isPassable())
                    return false;
            }
        }

        return true;
    }

    private boolean crossedPortal(Player player, Location from, Location to, Portal entry, Portal exit)
    {
        if (from.getWorld() == null || to.getWorld() == null
                || !from.getWorld().equals(entry.center().getWorld())
                || !to.getWorld().equals(entry.center().getWorld()))
            return false;

        final double entryAnchorHeight = anchorHeight(entry);
        final Location start = from.clone().add(0, entryAnchorHeight, 0);
        final Location end = to.clone().add(0, entryAnchorHeight, 0);
        final Vector normal = entry.normal();
        final double startDistance = start.toVector().subtract(entry.center().toVector()).dot(normal);
        final double endDistance = end.toVector().subtract(entry.center().toVector()).dot(normal);
        if (startDistance <= PORTAL_TRIGGER_DISTANCE || endDistance > PORTAL_TRIGGER_DISTANCE)
            return false;

        final double fraction = (startDistance - PORTAL_TRIGGER_DISTANCE) / (startDistance - endDistance);
        final Vector crossing = start.toVector()
                .add(end.toVector().subtract(start.toVector()).multiply(fraction));
        final Vector offset = crossing.subtract(entry.center().toVector());
        final double horizontal = offset.dot(right(entry));
        final double vertical = offset.dot(entry.up());
        if (Math.pow(horizontal / PORTAL_HALF_WIDTH, 2)
                + Math.pow(vertical / PORTAL_HALF_HEIGHT, 2) > 1)
            return false;

        final Vector incomingVelocity = estimateIncomingVelocity(player, from, to);
        final Vector transformedVelocity = transform(incomingVelocity, entry, exit);
        if (exit.normal().getY() > 0.5)
        {
            final double speedTowardEntry = Math.max(0, -incomingVelocity.dot(entry.normal()));
            transformedVelocity.add(exit.normal().clone()
                    .multiply(speedTowardEntry * (FLOOR_EXIT_FORWARD_MULTIPLIER - 1)));
            transformedVelocity.setY(transformedVelocity.getY() + FLOOR_EXIT_UPWARD_BOOST);
        }
        final Vector velocity = ensureOutwardVelocity(transformedVelocity, exit.normal());
        final Vector direction = transform(player.getLocation().getDirection(), entry, exit);
        final Vector exitAnchor = exit.center().toVector()
                .add(exit.normal().clone().multiply(0.8))
                .add(right(exit).multiply(horizontal))
                .add(exit.up().clone().multiply(vertical));
        final Location desiredDestination = exitAnchor.toLocation(exit.center().getWorld())
                .subtract(0, anchorHeight(exit), 0);
        desiredDestination.setDirection(direction);
        final Optional<Location> safeDestination = findSafeExit(player, desiredDestination, exit.normal());
        if (safeDestination.isEmpty())
            return false;

        teleporting.add(player.getUniqueId());
        try
        {
            if (!player.teleport(safeDestination.get()))
                return false;

            player.setVelocity(velocity);
            player.spawnParticle(Particle.PORTAL, player.getLocation(), 32, 0.25, 0.5, 0.25, 0.05);
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.0f);
            return true;
        }
        finally
        {
            teleporting.remove(player.getUniqueId());
        }
    }

    private static Optional<Location> findSafeExit(Player player, Location desired, Vector outward)
    {
        for (int attempt = 0; attempt <= EXIT_CLEARANCE_ATTEMPTS; attempt++)
        {
            final Location candidate = desired.clone()
                    .add(outward.clone().multiply(attempt * EXIT_CLEARANCE_STEP));
            if (hasRoomForPlayer(candidate))
                return Optional.of(candidate);
        }

        return Optional.empty();
    }

    private static boolean hasRoomForPlayer(Location location)
    {
        final World world = location.getWorld();
        if (world == null)
            return false;

        for (double x : new double[] {-PLAYER_HALF_WIDTH, 0, PLAYER_HALF_WIDTH})
        {
            for (double z : new double[] {-PLAYER_HALF_WIDTH, 0, PLAYER_HALF_WIDTH})
            {
                for (double y = 0.1; y < PLAYER_HEIGHT; y += 0.3)
                {
                    if (!world.getBlockAt(location.clone().add(x, y, z)).isPassable())
                        return false;
                }
            }
        }

        return true;
    }

    private void showPortal(Player owner, Portal portal, Color color)
    {
        if (portal == null)
            return;

        final Vector right = right(portal);
        final Particle.DustOptions dust = new Particle.DustOptions(color, 1.2f);
        for (int index = 0; index < PARTICLES_PER_PORTAL; index++)
        {
            final double angle = 2 * Math.PI * index / PARTICLES_PER_PORTAL;
            final Vector offset = right.clone().multiply(Math.cos(angle) * PORTAL_HALF_WIDTH)
                    .add(portal.up().clone().multiply(Math.sin(angle) * PORTAL_HALF_HEIGHT));
            owner.spawnParticle(Particle.DUST, portal.center().clone().add(offset), 1, 0, 0, 0, 0, dust);
        }
    }

    private static Vector right(Portal portal)
    {
        return portal.normal().clone().crossProduct(portal.up()).normalize();
    }

    private static Vector transform(Vector vector, Portal entry, Portal exit)
    {
        final Vector entryRight = right(entry);
        final Vector exitRight = right(exit);
        final double horizontal = vector.dot(entryRight);
        final double vertical = vector.dot(entry.up());
        final double forward = vector.dot(entry.normal());
        return exitRight.multiply(horizontal)
                .add(exit.up().clone().multiply(vertical))
                .subtract(exit.normal().clone().multiply(forward));
    }

    private static Vector estimateIncomingVelocity(Player player, Location from, Location to)
    {
        final Vector movement = to.toVector().subtract(from.toVector());
        final Vector velocity = player.getVelocity();
        if (movement.lengthSquared() < 1.0E-6)
            return velocity;

        return new Vector(
                selectIncomingComponent(movement.getX(), velocity.getX()),
                selectIncomingComponent(movement.getY(), velocity.getY()),
                selectIncomingComponent(movement.getZ(), velocity.getZ()));
    }

    private static double selectIncomingComponent(double movement, double velocity)
    {
        if (Math.abs(movement) < 0.01)
            return velocity;
        if (Math.signum(movement) != Math.signum(velocity))
            return movement;

        return Math.abs(movement) >= Math.abs(velocity) ? movement : velocity;
    }

    private static Vector ensureOutwardVelocity(Vector velocity, Vector exitNormal)
    {
        final double outwardSpeed = velocity.dot(exitNormal);
        if (outwardSpeed < MIN_EXIT_SPEED)
            velocity.add(exitNormal.clone().multiply(MIN_EXIT_SPEED - outwardSpeed));

        return velocity;
    }

    private static double anchorHeight(Portal portal)
    {
        if (portal.normal().getY() > 0.5)
            return 0;
        if (portal.normal().getY() < -0.5)
            return PLAYER_HEIGHT;
        return PLAYER_CENTER_HEIGHT;
    }

    public enum PortalColor
    {
        BLUE,
        ORANGE
    }

    public enum Mode
    {
        RESTRICTIVE,
        ANY
    }

    private record Portal(Location center, Vector normal, Vector up) {}

    private record Portals(Portal blue, Portal orange) {}

    private record Shot(UUID ownerId, PortalColor color, Mode mode) {}
}
