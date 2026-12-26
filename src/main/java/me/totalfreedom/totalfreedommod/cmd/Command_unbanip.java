package me.totalfreedom.totalfreedommod.cmd;

import java.net.InetAddress;

import org.bukkit.command.CommandSender;

import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;

@Command(name = "unbanip", description = "Unbans an IP address.", usage = "/unbanip <ip>")
@Permission(permission = "tfm.admin.ban")
public class Command_unbanip extends TFCommand
{
    @Callback
    public void unbanip(CommandSender sender, InetAddress ip)
    {
        if (!plugin().bans().isIpBanned(ip.getHostAddress()))
        {
            msg(sender, "<gray>That IP address is not banned.");
            return;
        }

        adminAction(sender, "<red>Unbanning an IP address");
        plugin().services().require(DiscordBridge.class).sendActionMessage(
                sender.getName(),
                "",
                "",
                ConfigEntry.DISCORD_IP_UNBAN_MESSAGE
        );
        plugin().bans().unbanIp(ip.getHostAddress());
    }
}
