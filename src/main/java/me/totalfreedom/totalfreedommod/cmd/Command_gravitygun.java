package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "gravitygun", description = "Get a Gravity Gun.", usage = "/gravitygun")
public class Command_gravitygun extends ShopAbilityCommand
{
    @Callback
    public void gravityGun(Player player)
    {
        giveShopItem(player, "gravitygun");
    }
}
