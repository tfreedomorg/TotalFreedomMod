package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class ChickenLauncher
{
    public static final ShopItem ITEM = new ShopItem(
            "chickenlauncher",
            "Chicken Launcher",
            400,
            Material.FEATHER,
            "/chickenlauncher",
            "Launch a chicken that bursts into feathers",
            ShopItem.Type.ABILITY);

    private ChickenLauncher()
    {
    }

    public static boolean launch(FreedomPlugin plugin, Player player, NamespacedKey chickenKey)
    {
        final Vector direction = player.getEyeLocation().getDirection().normalize();
        final Location spawnLocation = player.getEyeLocation().add(direction.clone().multiply(0.6));
        final Chicken chicken = player.getWorld().spawn(spawnLocation, Chicken.class, entity ->
        {
            entity.setAware(false);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            entity.setSilent(true);
            entity.setVelocity(direction.multiply(2.2).add(new Vector(0.0, 0.15, 0.0)));
            entity.getPersistentDataContainer().set(chickenKey, PersistentDataType.BYTE, (byte) 1);
        });
        if (!chicken.isValid())
            return false;

        new BukkitRunnable()
        {
            private int age;

            @Override
            public void run()
            {
                if (!chicken.isValid())
                {
                    cancel();
                    return;
                }

                if (chicken.isOnGround() || ++age >= 60)
                {
                    final Location location = chicken.getLocation();
                    chicken.remove();
                    location.getWorld().spawnParticle(
                            Particle.ITEM,
                            location,
                            12,
                            0.2,
                            0.2,
                            0.2,
                            0.0,
                            new ItemStack(Material.FEATHER));
                    location.getWorld().playSound(location, Sound.ENTITY_CHICKEN_DEATH, 1.0F, 1.0F);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    public static void removeAll(FreedomPlugin plugin, NamespacedKey chickenKey)
    {
        plugin.getServer().getWorlds().forEach(world -> world.getEntities().stream()
                .filter(Chicken.class::isInstance)
                .map(Chicken.class::cast)
                .filter(chicken -> chicken.getPersistentDataContainer()
                        .has(chickenKey, PersistentDataType.BYTE))
                .forEach(Chicken::remove));
    }
}
