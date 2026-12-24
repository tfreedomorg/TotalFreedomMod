package me.totalfreedom.totalfreedommod.shop.items;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.shop.ShopItem;
import me.totalfreedom.totalfreedommod.util.FTask;

public final class TorrentWhistle
{
    public static final ShopItem ITEM = new ShopItem(
            "torrentwhistle",
            "Torrent Whistle",
            2000,
            Material.GOAT_HORN,
            "/torrentwhistle",
            "Summon a temporary horse with a mid-air double jump",
            ShopItem.Type.ABILITY);

    private final FreedomPlugin plugin;
    private final Map<UUID, Horse> activeHorses = new HashMap<>();
    private final Set<UUID> doubleJumpsUsed = new HashSet<>();
    private final Set<UUID> jumpHeldPlayers = new HashSet<>();

    public TorrentWhistle(FreedomPlugin plugin)
    {
        this.plugin = plugin;
    }

    public boolean summon(Player player)
    {
        final UUID playerId = player.getUniqueId();
        final Horse existingHorse = activeHorses.get(playerId);
        if (existingHorse != null && existingHorse.isValid())
            return false;
        activeHorses.remove(playerId);
        doubleJumpsUsed.remove(playerId);
        jumpHeldPlayers.remove(playerId);

        final Horse horse = player.getWorld().spawn(player.getLocation(), Horse.class, entity ->
        {
            entity.setTamed(true);
            entity.setOwner(player);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            entity.setJumpStrength(1.0);
            entity.getInventory().setSaddle(new ItemStack(Material.SADDLE));
        });
        if (!horse.isValid() || !horse.addPassenger(player) || player.getVehicle() != horse)
        {
            horse.remove();
            return false;
        }

        activeHorses.put(playerId, horse);
        return true;
    }

    public void onInput(Player player, boolean jumping)
    {
        final UUID playerId = player.getUniqueId();
        if (!jumping)
        {
            jumpHeldPlayers.remove(playerId);
            return;
        }

        if (!jumpHeldPlayers.add(playerId))
            return;

        final Horse horse = activeHorses.get(playerId);
        if (horse == null || !horse.isValid() || player.getVehicle() != horse)
            return;

        if (horse.isOnGround())
        {
            doubleJumpsUsed.remove(playerId);
            return;
        }
        if (!doubleJumpsUsed.add(playerId))
            return;

        final Vector velocity = horse.getVelocity();
        velocity.setY(Math.max(0.85, velocity.getY() + 0.65));
        horse.setVelocity(velocity);
    }

    public void onDismount(EntityDismountEvent event)
    {
        if (!(event.getEntity() instanceof Player player)
                || !(event.getDismounted() instanceof Horse horse)
                || activeHorses.get(player.getUniqueId()) != horse)
            return;

        plugin.getServer().getScheduler().runTask(plugin, FTask.guard("Shop/TorrentWhistle/dismount", () ->
        {
            if (!horse.getPassengers().contains(player))
                removeHorse(player.getUniqueId());
        }));
    }

    public void tick()
    {
        final Iterator<Map.Entry<UUID, Horse>> iterator = activeHorses.entrySet().iterator();
        while (iterator.hasNext())
        {
            final Map.Entry<UUID, Horse> entry = iterator.next();
            final Player player = plugin.getServer().getPlayer(entry.getKey());
            final Horse horse = entry.getValue();
            if (player == null || !player.isOnline() || !horse.isValid() || player.getVehicle() != horse)
            {
                horse.remove();
                doubleJumpsUsed.remove(entry.getKey());
                jumpHeldPlayers.remove(entry.getKey());
                iterator.remove();
                continue;
            }

            if (horse.isOnGround())
                doubleJumpsUsed.remove(entry.getKey());
        }
    }

    public void onQuit(Player player)
    {
        removeHorse(player.getUniqueId());
    }

    public void removeAll()
    {
        activeHorses.keySet().stream().toList().forEach(this::removeHorse);
    }

    private void removeHorse(UUID playerId)
    {
        final Horse horse = activeHorses.remove(playerId);
        if (horse != null)
            horse.remove();
        doubleJumpsUsed.remove(playerId);
        jumpHeldPlayers.remove(playerId);
    }
}
