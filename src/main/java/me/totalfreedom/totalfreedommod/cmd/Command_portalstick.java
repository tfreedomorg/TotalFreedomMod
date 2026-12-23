package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "portalstick", description = "Get a Portal Stick.", usage = "/portalstick")
public class Command_portalstick extends ShopAbilityCommand
{
    @Callback
    public void portalStick(Player player)
    {
        giveShopItem(player, "portalstick");
    }
}
