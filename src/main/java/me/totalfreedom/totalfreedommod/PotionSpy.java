package me.totalfreedom.totalfreedommod;

import me.totalfreedom.totalfreedommod.bridge.EssentialsBridge;


import java.util.HashMap;
import java.util.Map;

import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.projectiles.ProjectileSource;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.util.FUtil;

import org.apache.commons.lang3.tuple.Pair;

public class PotionSpy extends FreedomService
{
    private static final long POTION_SPY_RESET_TIMEOUT = 60000L;

    private Map<Player, Pair<Integer, Long>> offenders = null;

    public PotionSpy(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        this.offenders = new HashMap<>();
    }

    @Override
    public void onStop()
    {
        this.offenders = null;
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPotionThrown(ProjectileLaunchEvent e)
    {
        // Make sure our list is initialized
        if (this.offenders == null)
            this.offenders = new HashMap<>();

        // Get what was thrown
        final Projectile projectile = e.getEntity();
        // Make sure it's a potion
        if (!(projectile instanceof final ThrownPotion potion))
            return;

        // Find out what threw the potion
        final ProjectileSource source = projectile.getShooter();
        // Make sure it's a player
        if (!(source instanceof final Player thrower))
            return;
        
        final boolean throwerIsAdmin = plugin.ranks().isAdmin(thrower);

        // Grab old data about the offender, if it exists
        final Pair<Integer, Long> offenderData = offenders.getOrDefault(thrower, Pair.of(0, System.currentTimeMillis()));
        final int amount = offenderData.getLeft() + 1;
        final long lastTime = offenderData.getRight();

        // Update the offender's information
        offenders.put(thrower, Pair.of(
            System.currentTimeMillis() - lastTime < POTION_SPY_RESET_TIMEOUT ? amount : 0,
            System.currentTimeMillis()));

        // Issue the message along 3^n, so less messages occur over time
        final double lg = Math.log(amount) / Math.log(3.0);
        if (Math.abs(lg - Math.floor(lg)) >= 0.01)
            return;

        // Only current admins may receive spy output, so a removed admin whose stored mode is still
        // on stops seeing it.
        plugin.players().getOnlineStaff().stream()
                .filter(player -> {
                    final PlayerData data = plugin.players().getData(player);
                    return data != null && data.getPotionSpyMode().shows(throwerIsAdmin);
                })
                .forEach(player ->
                        FUtil.playerMsg(
                                player,
                                Component.text(thrower.getName()).color(NamedTextColor.GRAY)
                                        .append(amount == 1
                                                ? Component.text(" threw a ")
                                                .append(potion.getItem().displayName())
                                                : Component.text(" has thrown ")
                                                .append(Component.text(String.valueOf(amount)))
                                                .append(Component.text(" potions")))
                                        .append(plugin.bridges().require(EssentialsBridge.class).isEssentialsEnabled()
                                                ? Component.text(" (")
                                                .append(Component.text("click to teleport")
                                                        .clickEvent(ClickEvent.runCommand(String.format(
                                                                "tppos %s %s %s 0 0 %s",
                                                                thrower.getX(),
                                                                thrower.getY(),
                                                                thrower.getZ(),
                                                                thrower.getWorld().getName()
                                                        ))))
                                                .append(Component.text(")"))
                                                : Component.text(String.format(
                                                " (at %d, %d, %d in %s)",
                                                (int) thrower.getX(),
                                                (int) thrower.getY(),
                                                (int) thrower.getZ(),
                                                thrower.getWorld().getName()
                                        )))
                        )
                );
    }
}
