package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.totalfreedommod.bridge.WorldEditBridge;

import me.totalfreedom.totalfreedommod.discord.DiscordBridge;

import me.totalfreedom.totalfreedommod.bridge.CoreProtectBridge;

import java.util.Date;
import java.util.List;

import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.totalfreedommod.banning.Ban;
import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.util.FUtil;

@Command(name = "ban", description = "Bans an online or previously known player and their known IP addresses.", usage = "/<command> [-s] [-nrb] <player> [reason]", aliases = {"gtfo"})
@Permission(permission = "tfm.admin.ban")
public class Command_ban extends TFCommand
{

    @Completer(value = "", position = 0)
    public List<String> completeTarget(CommandSender sender, String partial)
    {
        return NameCandidates.online(server(), partial);
    }

    @Completer(value = "", position = 1)
    public List<String> completeReason(CommandSender sender, String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }

    @Callback
    public void ban(CommandSender sender, String name, @Greedy String reason, @Switch("s") boolean silent, @Switch("nrb") boolean noRollback)
    {
        doBan(sender, name, reason, silent, noRollback);
    }

    @Callback
    public void banNoReason(CommandSender sender, String name, @Switch("s") boolean silent, @Switch("nrb") boolean noRollback)
    {
        doBan(sender, name, null, silent, noRollback);
    }

    private void doBan(CommandSender sender, String name, String reason, boolean silent, boolean noRollback)
    {
        final Player player = server().getPlayer(name);
        PlayerData data = BanCommandUtil.getData(plugin(), name, player);

        if (data == null)
        {
            msg(sender, "<gray>Can't find that player. Use /banname to ban an arbitrary name.");
            return;
        }

        name = BanCommandUtil.getCanonicalName(name, player, data);
        final boolean targetAdmin = (player != null && isAdmin(player)) || (data != null && data.isStaff());

        if (plugin().bans().getByUsername(name) != null)
        {
            msg(sender, "<gray><player> is already banned.",
                    Placeholder.unparsed("player", name));
            return;
        }

        List<String> ips = BanCommandUtil.getIps(player, data);
        final Date expiry = FUtil.parseDateOffset("24h");
        final Ban ban = BanCommandUtil.createFullBan(name, ips, sender, expiry, reason);
        if (player == null)
            ban.deferExpiry(expiry.getTime() - System.currentTimeMillis());

        if (!plugin().bans().addBan(ban.issuedAsGtfo()))
        {
            msg(sender, "<red>The ban could not be saved. An identical ban already exists.");
            return;
        }

        if (!silent && player != null)
        {
            MessageUtils.broadcast("<red><player> has been a VERY naughty, naughty boy.",
                    Placeholder.unparsed("player", name));
        }

        if (!silent)
        {
            adminAction(sender, player == null
                            ? "<red>Banning <player>. They're offline, so their 24-hour ban will take effect on their next login.<include_reason:\" - Reason: <yellow><reason>\":\"\">"
                            : "<red>Banning <player><include_reason:\" - Reason: <yellow><reason>\":\"\">",
                    Placeholder.unparsed("player", name),
                    Formatter.booleanChoice("include_reason", reason != null && !reason.isEmpty()),
                    Placeholder.unparsed("reason", reason != null ? reason : ""));
            plugin().services()
					.require(DiscordBridge.class)
					.sendBanMessage(sender.getName(), name, reason, player == null);

        }

        if (!noRollback && !targetAdmin)
        {
            plugin().bridges().require(CoreProtectBridge.class).rollbackAfterDisconnect(name);
        }

        if (player == null || !plugin().ranks().isAdmin(player))
        {
            data.setStrikes(0);
        }

        if (player != null)
        {
            if (!targetAdmin)
            {
                try
                {
                    plugin().bridges().require(WorldEditBridge.class).undo(player, 15);
                }
                catch (NoClassDefFoundError ignored)
                {
                }
            }

            if (!silent)
            {
                player.setOp(false);
                player.setGameMode(GameMode.SURVIVAL);
                player.getInventory().clear();
                smitePlayer(player);
            }

            kickPlayer(player, ban.bakeKickMessage());
        }
    }
}
