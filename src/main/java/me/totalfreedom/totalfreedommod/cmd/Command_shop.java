package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.totalfreedommod.util.FLog;

@Command(name = "shop", description = "Browse and purchase shop items.", usage = "/shop")
public class Command_shop extends TFCommand
{
    @Callback
    public void shop(Player player)
    {
        try
        {
            plugin().shop().openMenu(player);
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not open the shop for {}", player.getName(), ex);
            msg(player, "<red>The shop is currently unavailable.");
        }
    }
}
