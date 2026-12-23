package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "grapplinghook", description = "Get a Grappling Hook.", usage = "/grapplinghook")
public class Command_grapplinghook extends ShopAbilityCommand
{
    @Callback
    public void grapplingHook(Player player)
    {
        giveShopItem(player, "grapplinghook");
    }
}
