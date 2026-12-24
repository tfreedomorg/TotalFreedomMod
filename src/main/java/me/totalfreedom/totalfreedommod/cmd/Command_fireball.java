package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "fireball", description = "Get a Fire Ball charge.", usage = "/fireball")
public class Command_fireball extends ShopAbilityCommand
{
    @Callback
    public void fireball(Player player)
    {
        giveShopItem(player, "fireball");
    }
}
