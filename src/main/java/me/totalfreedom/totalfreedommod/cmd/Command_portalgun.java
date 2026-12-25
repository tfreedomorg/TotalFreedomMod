package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "portalgun", description = "Get a Portal Gun.", usage = "/portalgun")
public class Command_portalgun extends ShopAbilityCommand
{
    @Callback
    public void portalGun(Player player)
    {
        giveShopItem(player, "portalstick");
    }
}
