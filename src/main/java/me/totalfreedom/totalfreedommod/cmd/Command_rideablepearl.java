package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "rideablepearl", description = "Get a Rideable Ender Pearl.", usage = "/rideablepearl")
public class Command_rideablepearl extends ShopAbilityCommand
{
    @Callback
    public void rideablePearl(Player player)
    {
        giveShopItem(player, "rideablepearl");
    }
}
