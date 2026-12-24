package me.totalfreedom.totalfreedommod.shop.items;

import org.bukkit.Material;

import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class LoginMessages
{
    public static final ShopItem ITEM = new ShopItem(
            "loginmessages",
            "Login Messages",
            0,
            Material.NAME_TAG,
            "/loginmessages",
            "Browse and select a custom login message",
            ShopItem.Type.MENU);

    private LoginMessages()
    {
    }
}
