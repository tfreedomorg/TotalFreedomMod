package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;
import java.util.Locale;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Completer;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.totalfreedommod.fun.ChatReaction;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;

@Command(name = "reaction", description = "Change your chat reaction settings.",
        usage = "/reaction toggle <sound|title_bar>")
@Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.player.list")
public class Command_reaction extends TFCommand
{
    @Callback
    @Subcommand("toggle sound")
    public void toggleSound(Player player)
    {
        final boolean enabled = plugin().services().require(ChatReaction.class).toggleSound(player);
        msg(player, "<gray>Reaction sounds are now <status:enabled:disabled>.",
                Formatter.booleanChoice("status", enabled));
    }

    @Callback
    @Subcommand("toggle title_bar")
    public void toggleTitleBar(Player player)
    {
        final boolean enabled = plugin().services().require(ChatReaction.class).toggleTitleBar(player);
        msg(player, "<gray>The reaction bar is now <status:enabled:disabled>.",
                Formatter.booleanChoice("status", enabled));
    }

    @Completer(value = "toggle", position = 0)
    public List<String> completeToggle(CommandSender sender, String partial)
    {
        return List.of("sound", "title_bar")
                .stream()
                .filter(option -> option.startsWith(partial.toLowerCase(Locale.ROOT)))
                .toList();
    }

}
