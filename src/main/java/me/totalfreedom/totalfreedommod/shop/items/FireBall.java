package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.entity.SmallFireball;
import org.bukkit.persistence.PersistentDataType;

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

    public static boolean use(Player player, NamespacedKey abilityItemKey, NamespacedKey launchKey)
    {
        player.getPersistentDataContainer().set(launchKey, PersistentDataType.BYTE, (byte) 1);
        final SmallFireball fireball;
        try
        {
            fireball = player.launchProjectile(SmallFireball.class);
        }
        finally
        {
            player.getPersistentDataContainer().remove(launchKey);
        }

        if (!fireball.isValid())
            return false;

        fireball.setIsIncendiary(false);
        fireball.setYield(0.0F);
        fireball.getPersistentDataContainer().set(abilityItemKey, PersistentDataType.STRING, ITEM.id());
        return true;
    }
}
