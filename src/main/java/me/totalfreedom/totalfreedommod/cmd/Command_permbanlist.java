package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.totalfreedommod.banning.PermbanList;

import java.util.List;
import java.util.Set;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.totalfreedommod.util.FUtil;

@Command(name = "permbanlist", aliases = "pbanlist", description = "Shows all permanently banned players and IP addresses.", usage = "/<command> [page]")
@Permission(permission = "tfm.admin.banlist")
public class Command_permbanlist extends TFCommand
{
    private static final int ENTRIES_PER_PAGE = 10;

    @Callback
    public void showFirstPage(CommandSender sender)
    {
        showPage(sender, 1);
    }

    @Callback
    public void showPage(CommandSender sender, int page)
    {
        final PermbanList permbans = plugin().services().require(PermbanList.class);
        final Set<String> ips = permbans.getPermbannedIps();
        final boolean admin = isAdmin(sender);

        // IP permbans are stored under their address, which only admins may see.
        final List<String> permbanNames = permbans.getPermbannedNames()
                                                  .stream()
                                                  .filter(name -> admin || !ips.contains(name))
                                                  .map(name -> ips.contains(name) ? FUtil.sanitizeIp(sender, name) : name)
                                                  .sorted(String.CASE_INSENSITIVE_ORDER)
                                                  .toList();

        if (permbanNames.isEmpty())
        {
            msg(sender, "<red>There are currently no permanently banned players.");
            return;
        }

        final int totalPages = (int) Math.ceil((double) permbanNames.size() / ENTRIES_PER_PAGE);

        if (page < 1 || page > totalPages)
        {
            msg(sender, "<red>Invalid page. Please choose a page from 1 to <total>.", Formatter.number("total", totalPages));
            return;
        }

        final int startIndex = (page - 1) * ENTRIES_PER_PAGE;
        final int endIndex = Math.min(startIndex + ENTRIES_PER_PAGE, permbanNames.size());
        final List<String> pageEntries = permbanNames.subList(startIndex, endIndex);

        msg(sender, "<dark_red>Permbans (<page>/<total>): <white><entries>",
                Formatter.number("page", page),
                Formatter.number("total", totalPages),
                Formatter.joining("entries", pageEntries.stream()
                                                             .map(name -> MessageUtils.parse(name + "<gray>, <white>"))
                                                             .toList()));

        if (page < totalPages)
        {
            msg(sender, "<gray>Use /permbanlist <next> to view the next page.", Formatter.number("next", page + 1));
        }
    }
}
