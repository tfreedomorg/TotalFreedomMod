package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class RideablePearl
{
    public static final ShopItem ITEM = new ShopItem(
            "rideablepearl",
            "Rideable Ender Pearl",
            700,
            Material.ENDER_PEARL,
            "/rideablepearl",
            "An ender pearl you can ride",
            ShopItem.Type.ABILITY);

    private RideablePearl()
    {
    }

    public static boolean use(FreedomPlugin plugin, Player player)
    {
        final EnderPearl pearl = player.launchProjectile(EnderPearl.class);
        if (!pearl.isValid())
            return false;

        final ArmorStand seat = player.getWorld().spawn(pearl.getLocation(), ArmorStand.class, armorStand ->
        {
            armorStand.setInvisible(true);
            armorStand.setGravity(false);
            armorStand.setInvulnerable(true);
            armorStand.setMarker(false);
            armorStand.setPersistent(false);
            armorStand.setSilent(true);
        });
        if (!seat.isValid() || !seat.addPassenger(player) || player.getVehicle() != seat)
        {
            seat.remove();
            pearl.remove();
            return false;
        }

        new BukkitRunnable()
        {
            private double passengerOffset;
            private boolean positioned;

            @Override
            public void run()
            {
                if (!player.isOnline() || !pearl.isValid() || !seat.isValid())
                {
                    seat.remove();
                    pearl.remove();
                    cancel();
                    return;
                }

                if (player.getVehicle() != seat)
                {
                    seat.remove();
                    pearl.remove();
                    cancel();
                    return;
                }

                if (!positioned)
                {
                    passengerOffset = player.getLocation().getY() - seat.getLocation().getY();
                    positioned = true;
                }

                final Location seatLocation = pearl.getLocation();
                seatLocation.setY(seatLocation.getY() + 0.15 - passengerOffset);
                if (!seat.teleport(seatLocation))
                {
                    seat.remove();
                    pearl.remove();
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);

        return true;
    }
}
