package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.player.PlayerData;

@Command(name = "shush", description = "Silently restricts a player's public chat.", usage = "/shush <player>", aliases = "shdwo")
@Permission(permission = "tfm.admin.shush")
public class Command_shush extends TFCommand
{
    @Completer(value = "", position = 0)
    public List<String> completeTarget(final CommandSender sender, final String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }

    @Callback
    public void shush(final CommandSender sender, final String playerName)
    {
        final Player player = getPlayer(playerName);

        if (plugin().ranks().isAdmin(player))
        {
            msg(sender, "<red>You cannot shush an admin.");
            return;
        }

        final PlayerData data = plugin().players().getData(player);
        data.setShushed(!data.isShushed());

        msg(sender, data.isShushed()
                        ? "<gray>Shushed <player>."
                        : "<gray>Unshushed <player>.",
                Placeholder.unparsed("player", player.getName()));
    }
}