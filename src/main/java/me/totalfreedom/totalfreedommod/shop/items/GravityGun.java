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
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class GravityGun
{
    public static final ShopItem ITEM = new ShopItem(
            "gravitygun",
            "Gravity Gun",
            5000,
            Material.BLAZE_ROD,
            "/gravitygun",
            "Left-click to hold a mob, right-click to launch it.",
            ShopItem.Type.ABILITY);

    private static final double MAX_TARGET_DISTANCE = 12.0;
    private static final double HOLD_DISTANCE = 4.0;
    private static final double LAUNCH_SPEED = 1.8;
    private static final double MAX_FOLLOW_SPEED = 0.75;
    private static final double FOLLOW_STRENGTH = 0.3;
    private static final double FOLLOW_STOP_DISTANCE = 0.05;
    private static final int CIRCLE_PARTICLE_COUNT = 16;
    private static final int CIRCLE_PARTICLE_INTERVAL = 2;
    private static final Particle.DustOptions CAPTURE_COLOR =
            new Particle.DustOptions(Color.fromRGB(90, 190, 255), 1.0f);

    private final Map<UUID, HeldMob> heldMobs = new HashMap<>();
    private final Map<UUID, UUID> mobOwners = new HashMap<>();
    private int particleTicks;

    public boolean acquire(Player owner)
    {
        final Location eye = owner.getEyeLocation();
        final RayTraceResult result = owner.getWorld().rayTraceEntities(
                eye,
                eye.getDirection(),
                MAX_TARGET_DISTANCE,
                0.5,
                entity -> entity instanceof Mob);
        if (result == null || !(result.getHitEntity() instanceof Mob mob))
            return false;

        return acquire(owner, mob);
    }

    public boolean acquire(Player owner, Mob mob)
    {
        if (!mob.isValid() || mob.isDead() || !mob.getWorld().equals(owner.getWorld())
                || mob.getLocation().distanceSquared(owner.getLocation()) > MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE
                || mob.isInsideVehicle() || !mob.getPassengers().isEmpty())
            return false;

        final UUID ownerId = owner.getUniqueId();
        final UUID mobId = mob.getUniqueId();
        final UUID currentOwner = mobOwners.get(mobId);
        if (currentOwner != null && !currentOwner.equals(ownerId))
            return false;

        final HeldMob current = heldMobs.get(ownerId);
        if (current != null && current.mob() == mob)
            return true;

        release(ownerId);

        final HeldMob held = new HeldMob(mob, mob.isAware(), mob.hasGravity(), mob.isPersistent());
        mob.setAware(false);
        mob.setGravity(false);
        mob.setPersistent(true);
        mob.setVelocity(new Vector());
        heldMobs.put(ownerId, held);
        mobOwners.put(mobId, ownerId);
        return true;
    }

    public boolean launch(Player owner)
    {
        final UUID ownerId = owner.getUniqueId();
        final HeldMob held = heldMobs.remove(ownerId);
        if (held == null)
            return false;

        mobOwners.remove(held.mob().getUniqueId());
        restore(held);
        if (!held.mob().isValid() || held.mob().isDead())
            return false;

        final Vector velocity = owner.getEyeLocation().getDirection().normalize().multiply(LAUNCH_SPEED);
        velocity.setY(velocity.getY() + 0.35);
        held.mob().setVelocity(velocity);
        return true;
    }

    public void tick(Predicate<Player> isHoldingGun)
    {
        if (heldMobs.isEmpty())
            return;

        final boolean showParticles = ++particleTicks >= CIRCLE_PARTICLE_INTERVAL;
        if (showParticles)
            particleTicks = 0;

        for (UUID ownerId : List.copyOf(heldMobs.keySet()))
        {
            final HeldMob held = heldMobs.get(ownerId);
            final Player owner = Bukkit.getPlayer(ownerId);
            if (held == null)
                continue;

            if (owner == null || !owner.isOnline() || !isHoldingGun.test(owner)
                    || !held.mob().isValid() || held.mob().isDead()
                    || !held.mob().getWorld().equals(owner.getWorld()))
            {
                release(ownerId);
                continue;
            }

            moveHeldMob(owner, held.mob());
            if (showParticles)
                showCaptureCircle(owner, held.mob());
        }
    }

    public void clear(Player owner)
    {
        release(owner.getUniqueId());
    }

    public void clearAll()
    {
        List.copyOf(heldMobs.keySet()).forEach(this::release);
    }

    private void moveHeldMob(Player owner, Mob mob)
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
            mob.setVelocity(new Vector());
            return;
        }

        final Location target = eye.clone().add(direction.multiply(distance))
                .subtract(0, mob.getHeight() / 2.0, 0);
        if (!hasRoomFor(mob, target))
        {
            mob.setVelocity(new Vector());
            return;
        }

        final Location current = mob.getLocation();
        final Vector displacement = target.toVector().subtract(current.toVector());
        final double distanceToTarget = displacement.length();
        if (distanceToTarget < FOLLOW_STOP_DISTANCE)
        {
            mob.setVelocity(new Vector());
            return;
        }

        final double speed = Math.min(MAX_FOLLOW_SPEED, distanceToTarget * FOLLOW_STRENGTH);
        mob.setVelocity(displacement.normalize().multiply(speed));
    }

    private static boolean hasRoomFor(Mob mob, Location destination)
    {
        final World world = destination.getWorld();
        if (world == null)
            return false;

        final double radius = Math.max(0.2, mob.getWidth() / 2.0 - 0.05);
        for (double x : new double[] {-radius, radius})
        {
            for (double z : new double[] {-radius, radius})
            {
                for (double y = 0.1; y < mob.getHeight(); y += 0.5)
                {
                    final Location sample = destination.clone().add(x, y, z);
                    if (!world.getBlockAt(sample).isPassable())
                        return false;
                }
            }
        }
        return true;
    }

    private void showCaptureCircle(Player owner, Mob mob)
    {
        final Location center = mob.getLocation().add(0, mob.getHeight() / 2.0, 0);
        final double radius = Math.max(0.65, mob.getWidth() / 2.0 + 0.3);
        for (int index = 0; index < CIRCLE_PARTICLE_COUNT; index++)
        {
            final double angle = Math.PI * 2 * index / CIRCLE_PARTICLE_COUNT;
            final Location particleLocation = center.clone()
                    .add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            owner.spawnParticle(Particle.DUST, particleLocation, 1, 0, 0, 0, 0, CAPTURE_COLOR);
        }
    }

    private void release(UUID ownerId)
    {
        final HeldMob held = heldMobs.remove(ownerId);
        if (held == null)
            return;

        mobOwners.remove(held.mob().getUniqueId());
        restore(held);
    }

    private static void restore(HeldMob held)
    {
        final Mob mob = held.mob();
        if (!mob.isValid() || mob.isDead())
            return;

        mob.setAware(held.aware());
        mob.setGravity(held.hasGravity());
        mob.setPersistent(held.persistent());
        mob.setVelocity(new Vector());
    }

    private record HeldMob(Mob mob, boolean aware, boolean hasGravity, boolean persistent)
    {
    }
}
