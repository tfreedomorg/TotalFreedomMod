package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "chickenlauncher", description = "Get a Chicken Launcher.", usage = "/chickenlauncher")
public class Command_chickenlauncher extends ShopAbilityCommand
{
    @Callback
    public void chickenLauncher(Player player)
    {
        giveShopItem(player, "chickenlauncher");
    }
}
