package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.totalfreedommod.util.FLog;

@Command(name = "loginmessages", description = "Browse and select custom login messages.", usage = "/loginmessages")
public class Command_loginmessages extends TFCommand
{
    @Callback
    public void loginMessages(Player player)
    {
        try
        {
            plugin().shop().openLoginMessageMenu(player);
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not open login messages for {}", player.getName(), ex);
            msg(player, "<red>Login messages are currently unavailable.");
        }
    }
}
