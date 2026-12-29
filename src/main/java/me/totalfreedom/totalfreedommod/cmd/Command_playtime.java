package me.totalfreedom.totalfreedommod.cmd;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.player.PlaytimeService;

@Command(name = "playtime", description = "Shows how long you or another player has played here.", usage = "/<command> [player]")
@Permission(permission = "tfm.player.playtime")
public class Command_playtime extends TFCommand
{
    @Completer(value = "", position = 0)
    public List<String> completePlayer(CommandSender sender, String partial)
    {
        return NameCandidates.online(server(), partial);
    }

    @Callback
    @Permission(permission = "tfm.player.playtime", source = SourceType.ONLY_IN_GAME)
    public void showOwn(Player sender)
    {
        msg(sender, "<gray>You have played for <green><time></green>.",
                Placeholder.unparsed("time", playtimeOf(sender, getData(sender))));
    }

    /**
     * Takes a username rather than a {@code PlayerData}, which would also match the nickname of a
     * vanished admin and so give them away.
     */
    @Callback
    public void showOther(CommandSender sender, String name)
    {
        final Optional<PlayerData> target = Optional.ofNullable(plugin().players().getData(name));

        if (target.isEmpty())
        {
            msg(sender, PLAYER_NOT_FOUND);
            return;
        }

        msg(sender, "<gray><green><player></green> has played for <green><time></green>.",
                Placeholder.unparsed("player", target.get().getUsername()),
                Placeholder.unparsed("time", playtimeOf(sender, target.get())));
    }

    private String playtimeOf(CommandSender viewer, PlayerData data)
    {
        return format(plugin().services()
                              .require(PlaytimeService.class)
                              .getPlaytime(viewer, data.getUuid()));
    }

    private static String format(Duration playtime)
    {
        if (playtime.toDays() > 0)
            return String.format("%dd %dh %dm", playtime.toDays(), playtime.toHoursPart(), playtime.toMinutesPart());

        if (playtime.toHours() > 0)
            return String.format("%dh %dm", playtime.toHours(), playtime.toMinutesPart());

        return String.format("%dm", playtime.toMinutes());
    }
}
