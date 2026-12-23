package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.SmallFireball;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class FireBall
{
    public static final ShopItem ITEM = new ShopItem(
            "fireball",
            "Fire Ball",
            500,
            Material.FIRE_CHARGE,
            "/fireball",
            "A fire charge to yeet at people",
            ShopItem.Type.ABILITY);

    private FireBall()
    {
    }

    public static boolean use(Player player)
    {
        final SmallFireball fireball = player.launchProjectile(SmallFireball.class);
        if (!fireball.isValid())
            return false;

        fireball.setIsIncendiary(false);
        fireball.setYield(0.0F);
        return true;
    }
}
