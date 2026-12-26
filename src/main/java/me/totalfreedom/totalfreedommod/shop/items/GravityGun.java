package me.totalfreedom.totalfreedommod.shop.items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class GravityGun
{
    public static final ShopItem ITEM = new ShopItem(
            "gravitygun",
            "Gravity Gun",
            5000,
            Material.IRON_HORSE_ARMOR,
            "/gravitygun",
            "Left-click: pick up\nRight-click: launch\nPlayers must opt in.",
            ShopItem.Type.ABILITY);

    private static final double MAX_TARGET_DISTANCE = 12.0;
    private static final double HOLD_DISTANCE = 4.0;
    private static final double LAUNCH_SPEED = 1.8;
    private static final double SNEAK_LAUNCH_MULTIPLIER = 0.5;
    private static final double SPRINT_LAUNCH_MULTIPLIER = 1.5;
    private static final double MAX_FOLLOW_SPEED = 0.75;
    private static final double MAX_FOLLOW_ACCELERATION = 0.15;
    private static final double FOLLOW_STRENGTH = 0.3;
    private static final double FOLLOW_STOP_DISTANCE = 0.05;
    private static final int CIRCLE_PARTICLE_COUNT = 16;
    private static final int CIRCLE_PARTICLE_INTERVAL = 2;
    private static final Particle.DustOptions CAPTURE_COLOR =
            new Particle.DustOptions(Color.fromRGB(90, 190, 255), 1.0f);

    private final Map<UUID, HeldTarget> heldTargets = new HashMap<>();
    private final Map<UUID, UUID> targetOwners = new HashMap<>();
    private final Map<UUID, Vector> followVelocities = new HashMap<>();
    private final Map<UUID, Boolean> pendingGravityRestores = new HashMap<>();
    private int particleTicks;

    public boolean acquire(Player owner, Predicate<Player> mayTargetPlayers)
    {
        final Location eye = owner.getEyeLocation();
        final RayTraceResult result = owner.getWorld().rayTraceEntities(
                eye,
                eye.getDirection(),
                MAX_TARGET_DISTANCE,
                0.5,
                entity -> entity != owner);
        if (result == null || result.getHitEntity() == null)
            return false;

        return acquire(owner, result.getHitEntity(), mayTargetPlayers);
    }

    public boolean acquire(Player owner, Entity target, Predicate<Player> mayTargetPlayers)
    {
        if (target == owner
                || target instanceof Player targetPlayer && !mayTargetPlayers.test(targetPlayer)
                || !target.isValid()
                || target.isDead()
                || !target.getWorld().equals(owner.getWorld())
                || target.getLocation().distanceSquared(owner.getLocation())
                        > MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE
                || target.isInsideVehicle()
                || !target.getPassengers().isEmpty())
            return false;

        final UUID ownerId = owner.getUniqueId();
        final UUID targetId = target.getUniqueId();
        final UUID currentOwner = targetOwners.get(targetId);
        if (currentOwner != null && !currentOwner.equals(ownerId))
            return false;

        final HeldTarget current = heldTargets.get(ownerId);
        if (current != null && current.entity() == target)
            return true;

        release(ownerId);

        final Mob mob = target instanceof Mob value ? value : null;
        final HeldTarget held = new HeldTarget(
                target,
                mob != null && mob.isAware(),
                target.hasGravity(),
                mob != null && mob.isPersistent());
        if (mob != null)
        {
            mob.setAware(false);
            mob.setPersistent(true);
        }
        target.setGravity(false);
        target.setVelocity(new Vector());
        heldTargets.put(ownerId, held);
        targetOwners.put(targetId, ownerId);
        followVelocities.put(targetId, new Vector());

        if (target instanceof Player targetPlayer)
        {
            targetPlayer.sendActionBar(Component.text("Gravity Gun: sneak to break free", NamedTextColor.AQUA));
            showCaptureCircle(targetPlayer, target);
        }
        return true;
    }

    public boolean launch(Player owner)
    {
        final UUID ownerId = owner.getUniqueId();
        final HeldTarget held = heldTargets.remove(ownerId);
        if (held == null)
            return false;

        final UUID targetId = held.entity().getUniqueId();
        targetOwners.remove(targetId);
        followVelocities.remove(targetId);
        restore(held);
        if (!held.entity().isValid() || held.entity().isDead())
            return false;

        final double launchMultiplier = owner.isSneaking()
                ? SNEAK_LAUNCH_MULTIPLIER
                : owner.isSprinting() ? SPRINT_LAUNCH_MULTIPLIER : 1.0;
        final Vector velocity = owner.getEyeLocation().getDirection().normalize().multiply(LAUNCH_SPEED);
        velocity.setY(velocity.getY() + 0.35);
        velocity.multiply(launchMultiplier);
        held.entity().setVelocity(velocity);
        return true;
    }

    public boolean release(Player owner)
    {
        final UUID ownerId = owner.getUniqueId();
        if (!heldTargets.containsKey(ownerId))
            return false;

        release(ownerId);
        return true;
    }

    public void tick(Predicate<Player> isHoldingGun, Predicate<Player> mayTargetPlayers)
    {
        if (heldTargets.isEmpty())
            return;

        final boolean showParticles = ++particleTicks >= CIRCLE_PARTICLE_INTERVAL;
        if (showParticles)
            particleTicks = 0;

        for (UUID ownerId : List.copyOf(heldTargets.keySet()))
        {
            final HeldTarget held = heldTargets.get(ownerId);
            final Player owner = Bukkit.getPlayer(ownerId);
            if (held == null)
                continue;

            if (owner == null || !owner.isOnline() || !isHoldingGun.test(owner)
                    || !held.entity().isValid() || held.entity().isDead()
                    || !held.entity().getWorld().equals(owner.getWorld())
                    || held.entity() instanceof Player target && !mayTargetPlayers.test(target))
            {
                release(ownerId);
                continue;
            }

            moveHeldTarget(owner, held.entity());
            if (showParticles)
            {
                showCaptureCircle(owner, held.entity());
                if (held.entity() instanceof Player target)
                    showCaptureCircle(target, target);
            }
        }
    }

    public void onPlayerTeleport(PlayerTeleportEvent event)
    {
        releaseTarget(event.getPlayer());
    }

    public void onPlayerRespawn(PlayerRespawnEvent event)
    {
        final Player player = event.getPlayer();
        final Boolean hasGravity = pendingGravityRestores.remove(player.getUniqueId());
        if (hasGravity == null)
            return;

        player.setGravity(hasGravity);
        player.setVelocity(new Vector());
        player.setFallDistance(0);
    }

    public void onPlayerQuit(Player player)
    {
        clear(player);
    }

    public void releaseTarget(Player target)
    {
        final UUID ownerId = targetOwners.get(target.getUniqueId());
        if (ownerId != null)
            release(ownerId);
    }

    public void clear(Player player)
    {
        release(player.getUniqueId());
        releaseTarget(player);
    }

    public void clearAll()
    {
        List.copyOf(heldTargets.keySet()).forEach(this::release);
        pendingGravityRestores.clear();
    }

    private void moveHeldTarget(Player owner, Entity target)
    {
        final Location eye = owner.getEyeLocation();
        final Vector direction = eye.getDirection().normalize();
        final World world = owner.getWorld();
        double distance = HOLD_DISTANCE;
        final RayTraceResult blockHit = world.rayTraceBlocks(
                eye,
                direction,
                HOLD_DISTANCE,
                FluidCollisionMode.NEVER,
                true);
        if (blockHit != null)
            distance = Math.min(distance, blockHit.getHitPosition().distance(eye.toVector()) - 0.75);
        if (distance < 0.75)
        {
            stopFollowing(target);
            return;
        }

        final Location destination = eye.clone().add(direction.multiply(distance))
                .subtract(0, target.getHeight() / 2.0, 0);
        if (!hasRoomFor(target, destination))
        {
            stopFollowing(target);
            return;
        }

        final Location current = target.getLocation();
        final Vector displacement = destination.toVector().subtract(current.toVector());
        final double distanceToTarget = displacement.length();
        if (distanceToTarget < FOLLOW_STOP_DISTANCE)
        {
            stopFollowing(target);
            return;
        }

        if (target instanceof Player)
        {
            final double speed = Math.min(MAX_FOLLOW_SPEED, distanceToTarget * FOLLOW_STRENGTH);
            applyFollowVelocity(target, displacement.normalize().multiply(speed));
            return;
        }

        final double step = Math.min(MAX_FOLLOW_SPEED, distanceToTarget * FOLLOW_STRENGTH);
        final Location next = current.clone().add(displacement.normalize().multiply(step));
        if (!hasRoomFor(target, next))
        {
            stopFollowing(target);
            return;
        }

        target.setVelocity(new Vector());
        target.teleport(next, PlayerTeleportEvent.TeleportCause.PLUGIN);
    }

    private void applyFollowVelocity(Entity target, Vector desiredVelocity)
    {
        final UUID targetId = target.getUniqueId();
        final Vector currentVelocity = followVelocities.getOrDefault(targetId, new Vector());
        final Vector velocityChange = desiredVelocity.subtract(currentVelocity);
        if (velocityChange.lengthSquared() > MAX_FOLLOW_ACCELERATION * MAX_FOLLOW_ACCELERATION)
            velocityChange.normalize().multiply(MAX_FOLLOW_ACCELERATION);

        final Vector smoothedVelocity = currentVelocity.add(velocityChange);
        followVelocities.put(targetId, smoothedVelocity.clone());
        target.setVelocity(smoothedVelocity);
    }

    private void stopFollowing(Entity target)
    {
        followVelocities.remove(target.getUniqueId());
        target.setVelocity(new Vector());
    }

    private static boolean hasRoomFor(Entity entity, Location destination)
    {
        final World world = destination.getWorld();
        if (world == null)
            return false;

        final double radius = Math.max(0.2, entity.getWidth() / 2.0 - 0.05);
        for (double x : new double[] {-radius, radius})
        {
            for (double z : new double[] {-radius, radius})
            {
                for (double y = 0.1; y < entity.getHeight(); y += 0.5)
                {
                    final Location sample = destination.clone().add(x, y, z);
                    if (!world.getBlockAt(sample).isPassable())
                        return false;
                }
            }
        }
        return true;
    }

    private void showCaptureCircle(Player viewer, Entity target)
    {
        final Location center = target.getLocation().add(0, target.getHeight() / 2.0, 0);
        final double radius = Math.max(0.65, target.getWidth() / 2.0 + 0.3);
        for (int index = 0; index < CIRCLE_PARTICLE_COUNT; index++)
        {
            final double angle = Math.PI * 2 * index / CIRCLE_PARTICLE_COUNT;
            final Location particleLocation = center.clone()
                    .add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            viewer.spawnParticle(Particle.DUST, particleLocation, 1, 0, 0, 0, 0, CAPTURE_COLOR);
        }
    }

    private void release(UUID ownerId)
    {
        final HeldTarget held = heldTargets.remove(ownerId);
        if (held == null)
            return;

        final UUID targetId = held.entity().getUniqueId();
        targetOwners.remove(targetId);
        followVelocities.remove(targetId);
        restore(held);
    }

    private void restore(HeldTarget held)
    {
        final Entity entity = held.entity();
        if (entity instanceof Player player && entity.isDead())
        {
            pendingGravityRestores.put(player.getUniqueId(), held.hasGravity());
            return;
        }
        if (!entity.isValid())
            return;

        if (entity instanceof Mob mob)
        {
            mob.setAware(held.aware());
            mob.setPersistent(held.persistent());
        }
        entity.setGravity(held.hasGravity());
        entity.setVelocity(new Vector());
    }

    private record HeldTarget(Entity entity, boolean aware, boolean hasGravity, boolean persistent)
    {
    }

}
