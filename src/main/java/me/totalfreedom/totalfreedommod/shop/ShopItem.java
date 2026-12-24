package me.totalfreedom.totalfreedommod.shop;

import org.bukkit.Material;

public record ShopItem(
        String id,
        String name,
        int price,
        Material icon,
        String abilityCommand,
        String description,
        Type type)
{
    public enum Type
    {
        ABILITY,
        MENU
    }
}
