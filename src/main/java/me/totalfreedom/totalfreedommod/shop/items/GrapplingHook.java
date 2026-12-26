package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Material;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class GrapplingHook
{
    public static final ShopItem ITEM = new ShopItem(
            "grapplinghook",
            "Grappling Hook",
            100,
            Material.FISHING_ROD,
            "/grapplinghook",
            "Be spider-man but ghetto",
            ShopItem.Type.ABILITY);

    private GrapplingHook()
    {
    }

    public static boolean use(Player player, FishHook hook)
    {
        final Vector pullDirection = hook.getLocation().toVector().subtract(player.getLocation().toVector());
        final double distance = pullDirection.length();
        if (distance == 0.0)
        {
            hook.remove();
            return false;
        }

        pullDirection.normalize().multiply(Math.min(1.8, 0.8 + distance * 0.06));
        pullDirection.setY(Math.min(1.2, pullDirection.getY() + 0.35));
        player.setVelocity(pullDirection);
        hook.remove();
        return true;
    }
}
