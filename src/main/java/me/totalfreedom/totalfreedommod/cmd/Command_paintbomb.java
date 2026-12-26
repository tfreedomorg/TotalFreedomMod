package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "paintbomb", description = "Get a Paint Bomb.", usage = "/paintbomb")
public class Command_paintbomb extends ShopAbilityCommand
{
    @Callback
    public void paintBomb(Player player)
    {
        giveShopItem(player, "paintbomb");
    }
}
