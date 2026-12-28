package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;

import me.totalfreedom.api.cmd.annotation.*;

@Command(name = "ops", description = "Manage operators", usage = "/ops")
@Permission(permission = "tfm.player.ops")
public class Command_ops extends TFCommand
{
    @Callback
    public void ops(CommandSender sender)
    {
        final int totalOps = server().getOperators().size();
        // Vanished admins count as offline, as they appear to everyone who can't see them
        final int onlineOps = (int) plugin().vanish()
                                            .visiblePlayersFor(sender)
                                            .stream()
                                            .filter(Player::isOp)
                                            .count();

        msg(sender, "<gray>Online OPs: <count>", Formatter.number("count", onlineOps));
        msg(sender, "<gray>Offline OPs: <count>", Formatter.number("count", totalOps - onlineOps));
        msg(sender, "<gray>Total OPs: <count>", Formatter.number("count", totalOps));
    }
}
