package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.totalfreedommod.discord.DiscordBridge;

import java.util.List;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.util.ChatMentionUtil;
import me.totalfreedom.totalfreedommod.util.FUtil;

@Command(name = "say", description = "Broadcasts the given message as the console, includes sender name.", usage = "/say <message>")
@Permission(permission = "tfm.admin.say")
public class Command_say extends TFCommand
{
    @Completer(value = "", position = 0)
    public List<String> completeMessage(CommandSender sender, String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }
    
    @Callback
    public void say(CommandSender sender, @Greedy String message)
    {
        final Component broadcast = MessageUtils.parse("<light_purple>[Server:<name>] ", Placeholder.unparsed("name", sender.getName()))
                .append(ChatMentionUtil.highlightAndPing(plugin(), FUtil.colorizeWithLinks(message, NamedTextColor.LIGHT_PURPLE), true));

        FUtil.bcastMsg(broadcast);
        plugin().services().require(DiscordBridge.class).sendBroadcastMessage(sender.getName(), MessageUtils.toPlainText(broadcast), ConfigEntry.DISCORD_SAY_MESSAGE);
    }
}
