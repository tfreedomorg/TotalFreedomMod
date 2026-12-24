package me.totalfreedom.totalfreedommod.cmd;

import com.google.common.net.InetAddresses;

import java.util.List;
import java.util.Set;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.api.cmd.CommandFailException;
import me.totalfreedom.totalfreedommod.banning.Ban;
import me.totalfreedom.totalfreedommod.banish.BanishManager;
import me.totalfreedom.totalfreedommod.bridge.CoreProtectBridge;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;
import me.totalfreedom.totalfreedommod.player.PlayerData;

@Command(name = "unban", description = "Unbans an online or offline player and linked IP addresses.", usage = "/unban [-s] [-r] <player>")
@Permission(permission = "tfm.admin.ban")
public class Command_unban extends TFCommand
{
    @Completer(value = "", position = 0)
    public List<String> completeTarget(CommandSender sender, String partial)
    {
        return NameCandidates.banned(plugin(), partial);
    }

    @Callback
    public void unban(CommandSender sender, String playerName, @Switch("s") boolean silent, @Switch("r") boolean restore)
    {
        Player player;
        try
        {
            player = getPlayer(playerName);
        }
        catch (CommandFailException ex)
        {
            player = null;
        }

        final PlayerData data = BanCommandUtil.getData(plugin(), playerName, player);
        final String name = BanCommandUtil.getCanonicalName(playerName, player, data);
        final Set<Ban> bans = BanCommandUtil.findLinkedBans(plugin(), playerName, player, data);
        final boolean wasBanished;
        try
        {
            wasBanished = plugin().services().require(BanishManager.class).release(playerName).isPresent();
        }
        catch (IllegalStateException ex)
        {
            msg(sender, "<red>Could not release banishment: <error>",
                    Placeholder.unparsed("error", ex.getMessage()));
            return;
        }

        if (bans.isEmpty() && !wasBanished)
        {
            msg(sender, "<gray>No ban on record for <player>.", Placeholder.unparsed("player", playerName));
            return;
        }

        for (Ban ban : bans)
        {
            plugin().bans().removeBan(ban);
        }

        if (!silent)
        {
            final String displayName = InetAddresses.isInetAddress(name) ? "an IP address" : name;

            adminAction(sender, "<red>Unbanning <player>", Placeholder.unparsed("player", displayName));

            plugin().services().require(DiscordBridge.class).sendActionMessage(
                    sender.getName(),
                    displayName,
                    "",
                    ConfigEntry.DISCORD_PLAYER_UNBAN_MESSAGE
            );
        }

        if (restore)
        {
            plugin().bridges().require(CoreProtectBridge.class).restore(name);
        }
    }
}
