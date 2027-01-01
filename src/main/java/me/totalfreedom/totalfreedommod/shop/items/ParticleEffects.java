package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Material;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class ParticleEffects
{
    public static final ShopItem ITEM = new ShopItem(
            "particleeffects",
            "Particle Effects",
            0,
            Material.END_CRYSTAL,
            "/particleeffects",
            "Browse and select persistent player particle effects",
            ShopItem.Type.MENU);

    private ParticleEffects()
    {
    }
}
