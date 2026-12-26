package me.totalfreedom.totalfreedommod.cmd;

import java.sql.SQLException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.totalfreedommod.eco.EcoPlayerData;
import me.totalfreedom.totalfreedommod.sql.adapter.EconomyRepository;

@Command(name = "baltop", description = "Show the players with the highest wallet balances.", usage = "/baltop [page]")
public class Command_baltop extends TFCommand
{
    private static final int ENTRIES_PER_PAGE = 10;

    @Callback
    public void baltop(CommandSender sender)
    {
        baltop(sender, 1);
    }

    @Callback
    public void baltop(CommandSender sender, int page)
    {
        if (page < 1)
        {
            msg(sender, "<red>Page must be greater than zero.");
            return;
        }

        final long offset = (long) (page - 1) * ENTRIES_PER_PAGE;
        if (plugin().database() == null || !plugin().database().isInitialized())
        {
            msg(sender, "<yellow>Database unavailable. Showing online players only.");
            sendOnlinePage(sender, page, offset);
            return;
        }

        final EconomyRepository repository = plugin().database().getEconomyRepository();
        async(task ->
        {
            try
            {
                final List<EcoPlayerData> balances = repository.findWalletBalancePage(ENTRIES_PER_PAGE + 1, offset);
                sync(() -> sendDatabasePage(sender, balances, page, offset), 0L);
            }
            catch (SQLException | IllegalStateException ex)
            {
                plugin().getLogger().warning("Wallet leaderboard lookup failed: " + ex.getMessage());
                sync(() -> msg(sender, "<red>Could not load the wallet leaderboard. Please try again later."), 0L);
            }
        }, 0L);
    }

    private void sendDatabasePage(CommandSender sender, List<EcoPlayerData> balances, int page, long offset)
    {
        if (balances.isEmpty())
        {
            msg(sender, page == 1
                            ? "<gray>No players have a positive wallet balance."
                            : "<red>That page is empty.");
            return;
        }

        final boolean hasNext = balances.size() > ENTRIES_PER_PAGE;
        final List<EcoPlayerData> pageBalances = balances.stream()
                .limit(ENTRIES_PER_PAGE)
                .toList();
        msg(sender, "<gold>Wallet leaderboard — page <page>:", Formatter.number("page", page));
        for (int index = 0; index < pageBalances.size(); index++)
        {
            final EcoPlayerData balance = pageBalances.get(index);
            msg(sender, "<yellow><position>. <player> <gray>- <gold><balance> coins",
                    Formatter.number("position", offset + index + 1),
                    Placeholder.unparsed("player", balance.username()),
                    Formatter.number("balance", balance.walletBalance()));
        }

        sendNavigation(sender, page, hasNext);
    }

    private void sendOnlinePage(CommandSender sender, int page, long offset)
    {
        final Map<String, WalletBalance> loadedBalances = new HashMap<>();
        plugin().economy().getLoadedPlayers()
                .stream()
                .map(player -> new WalletBalance(player.name(), player.getWallet().balance()))
                .filter(balance -> balance.balance() > 0)
                .forEach(balance -> loadedBalances.put(key(balance.username()), balance));

        final List<WalletBalance> sortedBalances = loadedBalances.values()
                .stream()
                .sorted(Comparator.comparingInt(WalletBalance::balance)
                        .reversed()
                        .thenComparing(WalletBalance::username, String.CASE_INSENSITIVE_ORDER))
                .toList();

        if (offset >= sortedBalances.size())
        {
            msg(sender, "<red>That page is empty.");
            return;
        }

        final int start = (int) offset;
        final int end = Math.min(start + ENTRIES_PER_PAGE, sortedBalances.size());
        msg(sender, "<gold>Wallet leaderboard — page <page>:", Formatter.number("page", page));
        for (int index = start; index < end; index++)
        {
            final WalletBalance balance = sortedBalances.get(index);
            msg(sender, "<yellow><position>. <player> <gray>- <gold><balance> coins",
                    Formatter.number("position", index + 1),
                    Placeholder.unparsed("player", balance.username()),
                    Formatter.number("balance", balance.balance()));
        }

        sendNavigation(sender, page, end < sortedBalances.size());
    }

    private void sendNavigation(CommandSender sender, int page, boolean hasNext)
    {
        if (page > 1)
            msg(sender, "<gray>Previous page: /baltop <page>.",
                    Formatter.number("page", page - 1));

        if (hasNext)
            msg(sender, "<gray>Next page: /baltop <page>.",
                    Placeholder.unparsed("page", Long.toString((long) page + 1)));
    }

    private static String key(String username)
    {
        return username.toLowerCase(Locale.ROOT);
    }

    private record WalletBalance(String username, int balance) {}
}
