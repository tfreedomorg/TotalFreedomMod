package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.ChatManager;
import me.totalfreedom.api.util.FuzzyMatch;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;
import me.totalfreedom.totalfreedommod.discord.DiscordReportRelay;

@Command(name = "report", description = "Report a player for admins to see.", usage = "/report [handle] [list] <player> <reason>")
@Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.player.report")
public class Command_report extends TFCommand
{
    private static final int ENTRIES_PER_PAGE = 5;

    private void doReport(Player player, OfflinePlayer target, String reason)
    {
        if (player.getUniqueId().equals(target.getUniqueId()))
        {
            msg(player, "<red>Please, don't try to report yourself.");
            return;
        }

        final boolean sendFeedback = player.isOnline();
        if ((!target.isOnline() && !target.hasPlayedBefore()) || target.getName() == null)
        {
            if (sendFeedback)
                msg(player, "<red>That player cannot be found!");
            return;
        }

        if (plugin().players().getStaff().stream().anyMatch(staff -> staff.isActiveStaff() && staff.getUuid().equals(target.getUniqueId())))
        {
            if (sendFeedback)
                msg(player, "<red>Please use the <yellow><click:open_url:'https://forum.tfreedom.org/'>forums</click></yellow> for reporting admins.</red>");

            return;
        }

        plugin().services().require(ChatManager.class).reportAction(player, target, reason);
        plugin().services().require(DiscordBridge.class).sendReportMessage(player.getName(), target, reason);

        if (sendFeedback)
            msg(player, "<green>Thank you, your report has been successfully logged.");
    }

    private List<String> openReportTargets(Player sender, String partial)
    {
        final DiscordBridge bridge = plugin().services().require(DiscordBridge.class);
        return FuzzyMatch.filter(DiscordReportRelay.openTargets(bridge), partial);
    }

    @Completer(value = "", position = 0)
    public List<String> completeTarget(Player sender, String partial)
    {
        return NameCandidates.online(server(), partial);
    }

    @Completer(value = "list", position = 0)
    public List<String> completeList(Player sender, String partial)
    {
        if (!plugin().isAdmin(sender))
            return List.of();

        return openReportTargets(sender, partial);
    }

    @Completer(value = "handle", position = 0)
    public List<String> completeHandle(Player sender, String partial)
    {
        if (!plugin().isAdmin(sender))
            return List.of();

        return openReportTargets(sender, partial);
    }

    @Completer(value = "", position = 1)
    public List<String> completeReason(Player sender, String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }

    @Callback
    public void report(Player sender, @Resolve("PlayerName") String playerName, @Greedy String reason)
    {
        final Player online = server().getPlayerExact(playerName);
        if (online != null)
        {
            doReport(sender, online, reason);
            return;
        }

        final OfflinePlayer cached = server().getOfflinePlayerIfCached(playerName);
        if (cached != null)
        {
            doReport(sender, cached, reason);
            return;
        }

        async(t ->
        {
            final OfflinePlayer target;
            try
            {
                target = server().getOfflinePlayer(playerName);
            }
            catch (RuntimeException failure)
            {
                sync(() ->
                {
                    if (sender.isOnline())
                        msg(sender, "<red>Could not look up that player. Please try again later.");
                }, 0L);
                return;
            }

            sync(() -> doReport(sender, target, reason), 0L);
        }, 0L);
    }

    @Callback
    @Subcommand("list")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.admin.report.list")
    public void listAllReports(Player sender)
    {
        listReports(sender, null, 1);
    }

    @Callback
    @Subcommand("list")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.admin.report.list")
    public void listPlayerReports(Player sender, String playerOrPage)
    {
        if (!playerOrPage.matches("-?[0-9]+"))
        {
            listReports(sender, playerOrPage, 1);
            return;
        }

        try
        {
            listReports(sender, null, Integer.parseInt(playerOrPage));
        }
        catch (NumberFormatException ex)
        {
            msg(sender, "<red>Invalid page number.");
        }
    }

    @Callback
    @Subcommand("list")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.admin.report.list")
    public void listPlayerReportsPage(Player sender, String playerOrPage, int page)
    {
        listReports(sender, playerOrPage, page);
    }

    @Callback
    @Subcommand("handle")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.admin.report.handle")
    public void handleReport(Player sender, String playerName)
    {
        final DiscordBridge bridge = plugin().services().require(DiscordBridge.class);
        DiscordReportRelay.handleLatest(bridge, playerName, sender.getName())
                .subscribe(handled -> showHandleResult(sender, handled));
    }

    private void listReports(Player sender, String playerName, int page)
    {
        if (page < 1)
        {
            msg(sender, "<red>Invalid page. Please choose a page greater than zero.");
            return;
        }

        final DiscordBridge bridge = plugin().services().require(DiscordBridge.class);
        DiscordReportRelay.listOpen(bridge, playerName).subscribe(reports -> sync(() ->
        {
            if (reports.isEmpty())
            {
                msg(sender, "<red>No open reports.");
                return;
            }

            final int totalPages = 1 + (reports.size() - 1) / ENTRIES_PER_PAGE;
            if (page > totalPages)
            {
                msg(sender, "<red>Invalid page, please choose a page from 1 to <total>.",
                        Formatter.number("total", totalPages));
                return;
            }

            msg(sender, "<gold>Open reports (<red><reports></red>) • Page <red><page></red>/<red><total></red></gold>",
                    Formatter.number("reports", reports.size()),
                    Formatter.number("page", page),
                    Formatter.number("total", totalPages));

            final int start = (page - 1) * ENTRIES_PER_PAGE;
            final int end = start + Math.min(ENTRIES_PER_PAGE, reports.size() - start);
            for (final DiscordReportRelay.OpenReport report : reports.subList(start, end))
            {
                final Component check = Component.text("[✓] ").clickEvent(ClickEvent.callback(audience ->
                {
                    if (audience.equals(sender))
                        sync(() -> handleListedReport(sender, report), 0L);
                }));

                msg(sender,
                        "<green><hover:show_text:'<yellow>Mark this report as handled'><check></hover></green><gold><red><target></red> reported by <red><reporter></red><teleport> - \"<reason>\" • Opened</gold> <red><opened></red> ",
                        Placeholder.unparsed("opened", report.openedDate()),
                        Placeholder.component("check", check),
                        Placeholder.component("teleport", teleportLink(sender, report.location())),
                        Placeholder.unparsed("target", report.target()),
                        Placeholder.unparsed("reporter", report.reporter()),
                        Placeholder.unparsed("reason", report.reason()));
            }

            sendNavigation(sender, playerName, page, totalPages);
        }, 0L), _ -> sync(() ->
        {
            if (sender.isOnline())
                msg(sender, "<red>Could not load open reports.");
        }, 0L));
    }

    private record ReportLocation(String world, int x, int y, int z)
    {
        private static final Pattern FORMAT = Pattern.compile(
                "(?:Last known: )?(.+) \\(X: (-?[0-9]+), Y: (-?[0-9]+), Z: (-?[0-9]+)\\)");

        private static Optional<ReportLocation> parse(String value)
        {
            final Matcher match = FORMAT.matcher(value);
            if (!match.matches())
                return Optional.empty();

            try
            {
                return Optional.of(new ReportLocation(match.group(1), Integer.parseInt(match.group(2)),
                        Integer.parseInt(match.group(3)), Integer.parseInt(match.group(4))));
            }
            catch (NumberFormatException ex)
            {
                return Optional.empty();
            }
        }
    }

    private Component teleportLink(Player sender, String location)
    {
        return ReportLocation.parse(location)
                .<Component>map(destination -> Component.space().append(
                        Component.text("(click to teleport)", NamedTextColor.YELLOW)
                                .hoverEvent(HoverEvent.showText(Component.text(location, NamedTextColor.GRAY)))
                                .clickEvent(ClickEvent.callback(audience ->
                                {
                                    if (audience.equals(sender))
                                        sync(() -> teleportToReport(sender, destination), 0L);
                                }))))
                .orElseGet(Component::empty);
    }

    private void teleportToReport(Player sender, ReportLocation destination)
    {
        final World world = server().getWorld(destination.world());
        if (world == null)
        {
            msg(sender, "<red>The reported world is not loaded.");
            return;
        }

        final Location current = sender.getLocation().clone();
        final Location target = new Location(world, destination.x() + 0.5, destination.y(),
                destination.z() + 0.5, current.getYaw(), current.getPitch());
        if (destination.y() < world.getMinHeight() || destination.y() >= world.getMaxHeight()
                || !world.getWorldBorder().isInside(target))
        {
            msg(sender, "<red>The reported location is outside the world bounds.");
            return;
        }

        sender.teleportAsync(target).whenComplete((success, failure) ->
        {
            if (failure != null || !Boolean.TRUE.equals(success))
                sync(() ->
                {
                    if (sender.isOnline())
                        msg(sender, "<red>Could not teleport to the reported location.");
                }, 0L);
        });
    }

    private void sendNavigation(Player sender, String playerName, int page, int totalPages)
    {
        if (totalPages < 2)
        {
            return;
        }

        final String command = playerName == null ? "/report list" : "/report list " + playerName;
        final int firstWindowPage = Math.max(1, page - 2);
        final int lastWindowPage = Math.min(totalPages, page + 2);
        Component pages = Component.empty().append(pageButton(command, "‹", page - 1, page > 1));

        if (firstWindowPage > 1)
        {
            pages = pages.append(Component.space())
                    .append(pageLink(command, 1, false));
            if (firstWindowPage > 2)
            {
                pages = pages.append(Component.text(" … ", NamedTextColor.YELLOW));
            }
        }

        for (int currentPage = firstWindowPage; currentPage <= lastWindowPage; currentPage++)
        {
            pages = pages.append(Component.space())
                    .append(pageLink(command, currentPage, currentPage == page));
        }

        if (lastWindowPage < totalPages)
        {
            if (lastWindowPage < totalPages - 1)
            {
                pages = pages.append(Component.text(" … ", NamedTextColor.YELLOW));
            }
            pages = pages.append(Component.space())
                    .append(pageLink(command, totalPages, page == totalPages));
        }

        pages = pages.append(Component.space())
                .append(pageButton(command, "›", page + 1, page < totalPages));

        msg(sender, "<pages>", Placeholder.component("pages", pages));
    }

    private static Component pageHint(int page)
    {
        return Component.text("Go to page ", NamedTextColor.GOLD)
                .append(Component.text(Integer.toString(page), NamedTextColor.RED));
    }

    private static Component pageLink(String command, int page, boolean current)
    {
        final Component pageComponent = Component.text("[", NamedTextColor.GOLD)
                .append(Component.text(Integer.toString(page), NamedTextColor.RED))
                .append(Component.text("]", NamedTextColor.GOLD))
                .hoverEvent(HoverEvent.showText(pageHint(page)))
                .clickEvent(ClickEvent.runCommand(command + " " + page));

        return current ? pageComponent.decorate(TextDecoration.UNDERLINED) : pageComponent;
    }

    private static Component pageButton(String command, String label, int page, boolean enabled)
    {
        final Component button = Component.text("[" + label + "]", NamedTextColor.GOLD);
        if (enabled)
        {
            return button.hoverEvent(HoverEvent.showText(pageHint(page)))
                    .clickEvent(ClickEvent.runCommand(command + " " + page));
        }
        return button;
    }

    private void handleListedReport(Player sender, DiscordReportRelay.OpenReport report)
    {
        final DiscordBridge bridge = plugin().services().require(DiscordBridge.class);
        DiscordReportRelay.handleListed(bridge, report, sender.getName())
                .subscribe(handled -> showHandleResult(sender, handled));
    }

    private void showHandleResult(Player sender, boolean handled)
    {
        sync(() ->
        {
            if (sender.isOnline())
                msg(sender, handled ? "<green>Report handled." : "<red>Report not handled.");
        }, 0L);
    }
}
