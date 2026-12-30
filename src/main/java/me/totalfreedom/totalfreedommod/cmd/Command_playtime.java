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
import me.totalfreedom.totalfreedommod.player.Playtime;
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
        show(sender, getData(sender));
    }

    /**
     * Takes a username rather than a {@code PlayerData}, which would also match the nickname of a
     * vanished admin and so give them away.
     */
    @Callback
    public void showOther(CommandSender sender, String name)
    {
        Optional.ofNullable(plugin().players().getData(name))
                .ifPresentOrElse(target -> show(sender, target), () -> msg(sender, PLAYER_NOT_FOUND));
    }

    private void show(CommandSender sender, PlayerData target)
    {
        final Playtime playtime = plugin().services()
                                          .require(PlaytimeService.class)
                                          .getPlaytime(sender, target.getUuid());

        msg(sender, "<gray>Playtime of <green><player></green>: <green><total></green> total, <green><active></green> active, <green><afk></green> AFK.",
                Placeholder.unparsed("player", target.getUsername()),
                Placeholder.unparsed("total", format(playtime.total())),
                Placeholder.unparsed("active", format(playtime.active())),
                Placeholder.unparsed("afk", format(playtime.afk())));
    }

    private static String format(Duration time)
    {
        if (time.toDays() > 0)
            return String.format("%dd %dh %dm", time.toDays(), time.toHoursPart(), time.toMinutesPart());

        if (time.toHours() > 0)
            return String.format("%dh %dm", time.toHours(), time.toMinutesPart());

        return String.format("%dm", time.toMinutes());
    }
}
