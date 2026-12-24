package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "torrentwhistle", description = "Get a Torrent Whistle.", usage = "/torrentwhistle")
public class Command_torrentwhistle extends ShopAbilityCommand
{
    @Callback
    public void torrentWhistle(Player player)
    {
        giveShopItem(player, "torrentwhistle");
    }
}
