package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "architectsruler", description = "Get an Architect's Ruler.", usage = "/architectsruler")
public class Command_architectsruler extends ShopAbilityCommand
{
    @Callback
    public void architectsRuler(Player player)
    {
        giveShopItem(player, "architectsruler");
    }
}
