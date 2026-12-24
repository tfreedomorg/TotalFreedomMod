package me.totalfreedom.totalfreedommod.cmd;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.banning.Ban;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;
import me.totalfreedom.totalfreedommod.util.FUtil;

@Command(name = "banip", description = "Bans an IP address or all known IP addresses for a player for 24 hours.", usage = "/banip <player|ip> [reason]")
@Permission(permission = "tfm.admin.ban")
public class Command_banip extends TFCommand 
{
    
    // @Resolve("IPs") indicates to the command processor that the provided argument should be resolved via the InetAddressListResolver
    @Callback
    public void banIps(CommandSender sender, @Resolve(value = "IPs", strategy = "allowPlayers,all") List<InetAddress> addressList)
    {
        banIpsWithReason(sender, addressList, null);
    }
    
    @Completer(value = "", position = 1)
    public List<String> completeReason(CommandSender sender, String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }

    @Callback
    public void banIpsWithReason(CommandSender sender, @Resolve(value = "IPs", strategy = "allowPlayers,all") List<InetAddress> addressList, @Greedy String reason)
    {
        final boolean reachesAdmin = addressList.stream()
                                                .map(InetAddress::getHostAddress)
                                                .anyMatch(ip -> isProtectedAdminByIp(sender, ip));

        if (reachesAdmin)
        {
            msg(sender, "<red>You cannot IP-ban another admin.");
            return;
        }

        adminAction(sender, "<red>Banning <count> address<plural:es:> for 24 hours<include_reason:\" - Reason: <yellow><reason>\":\"\">",
                Formatter.number("count", addressList.size()),
                Formatter.booleanChoice("plural", addressList.size() != 1),
                Formatter.booleanChoice("include_reason", reason != null && !reason.isEmpty()),
                Placeholder.unparsed("reason", reason != null ? reason : ""));

        final int banned = addressList.stream()
                .filter(ip -> !plugin().bans().isIpBanned(ip.getHostAddress()))
                .mapToInt(ip ->
                {
                    final Ban ban = Ban.forPlayerIp(ip.getHostAddress(), sender, FUtil.parseDateOffset("24h"), reason);
                    BanCommandUtil.addRangeIpIfEnabled(ban, ip.getHostAddress());

                    if (!plugin().bans().addBan(ban.issuedByStaff()))
                        return 0;

                    server().getOnlinePlayers().stream()
                            .filter(player -> Optional.ofNullable(player.getAddress())
                                    .map(InetSocketAddress::getAddress)
                                    .filter(ip::equals)
                                    .isPresent())
                            .forEach(player -> kickPlayer(player, ban.bakeKickMessage()));

                    return 1;
                })
                .sum();

        if (banned > 0)
            plugin().services().require(DiscordBridge.class).sendBroadcastMessage(
                    sender.getName(),
                    String.format("%d %s", banned, banned == 1 ? "address" : "addresses"),
                    ConfigEntry.DISCORD_IP_BAN_MESSAGE
            );
    }
}