package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.totalfreedommod.discord.DiscordBridge;

import java.time.Duration;
import java.util.List;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;

import me.totalfreedom.api.cmd.FCommand;
import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Completer;
import me.totalfreedom.api.cmd.annotation.Greedy;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;

@Command(name = "warn", description = "Warns a player.", usage = "/<command> <player> <reason>")
@Permission(permission = "tfm.admin.warn")
public class Command_warn extends FCommand
{
    @Completer(value = "", position = 1)
    public List<String> completeReason(CommandSender sender, String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }

    @Callback
    public void warnPlayer(CommandSender sender, Player player, @Greedy String reason)
    {
        if (sender instanceof Player playerSender && playerSender.equals(player))
        {
            msg(sender, "<red>Please, don't try to warn yourself.");
            return;
        }

        if (isProtectedAdmin(sender, player))
            return;

        adminAction(sender, "<red>Warning <player>", Placeholder.unparsed("player", player.getName()));
        MessageUtils.broadcast("<red>  Reason: <yellow><reason>", MessageUtils.parsed("reason", reason));

        getData(player).incrementWarnings();
        plugin().database().recordPunishment(player, sender, "WARN", reason, null, "manual-warn");

        msg(player, "<red>[WARNING] You have received a warning: <yellow><reason>", MessageUtils.parsed("reason", reason));

        player.showTitle(Title.title(
                MessageUtils.parse("<red>You have received a warning"),
                MessageUtils.parse("<yellow>See chat for more information"),
                Title.Times.times(
                        Duration.ofMillis(500),
                        Duration.ofSeconds(3),
                        Duration.ofMillis(500)
                )
        ));

        msg(sender, "<green><player> has been successfully warned.", Placeholder.unparsed("player", player.getName()));

        plugin().services().require(DiscordBridge.class).sendActionMessage(sender.getName(), player.getName(), reason, ConfigEntry.DISCORD_PLAYER_WARN_MESSAGE);
    }
}
