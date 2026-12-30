package me.totalfreedom.totalfreedommod.util;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.PluginProvider;
import me.totalfreedom.totalfreedommod.rank.CustomRank;
import me.totalfreedom.api.rank.RankRole;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.title.Title;

/**
 * Plaintext online player list shared by automated console contexts.
 */
public final class PlayerListUtil
{
    private PlayerListUtil()
    {
    }

    /**
     * Every online player's name. Vanished admins are left out of the names and the count unless
     * {@code includeVanished}.
     */
    public static String buildPlainList(final boolean includeVanished)
    {
        final FreedomPlugin plugin = PluginProvider.get();
        final List<String> names = listedPlayers(includeVanished)
                                       .stream()
                                       .map(player -> listedName(plugin, player))
                                       .toList();

        return String.format("There are %s/%s players online:\n%s",
            names.size(),
            Bukkit.getMaxPlayers(),
            String.join(", ", names));
    }

    public static String buildRankList(final boolean includeVanished)
    {
        final FreedomPlugin plugin = PluginProvider.get();
        // If this somehow fails, just send back a list with no additional rank context
        if (plugin == null)
            return buildPlainList(includeVanished);

        final List<Player> players = listedPlayers(includeVanished);

        // Build a map from ranks to players that have that rank, with OP as a default
        final Map<CustomRank, List<Player>> playerRanks = new HashMap<>();
        final var defaultRank = plugin.ranks().getRegistry().byRole(RankRole.DEFAULT_OP).orElse(null);
        // Without an op rank in the registry there is no bucket to default anyone into, so fall
        // back to the plain listing rather than dropping unranked players from the output.
        if (defaultRank == null)
            return buildPlainList(includeVanished);

        final Map<Title, List<Player>> playerTitles = new HashMap<>();

        playerRanks.put(defaultRank, new ArrayList<>());
        for (final var player : players)
        {
            if (plugin.ranks().getDisplay(player) instanceof Title title)
            {
                playerTitles.computeIfAbsent(title, ignored -> new ArrayList<>()).add(player);
                continue;
            }

            final var admin = plugin.players().getVerifiedStaff(player);
            // If they're an admin, we can pull their rank
            if (admin.isPresent())
            {
                final var rank = admin.get().getRankId().map(plugin.ranks()::getCustomRank).orElse(null);
                if (rank == null)
                {
                    // Give them OP if somehow they don't have a rank
                    playerRanks.get(defaultRank).add(player);
                    continue;
                }
                // Add the player to their corresponding list, or create the list if it doesn't exist yet
                if (!playerRanks.containsKey(rank))
                    playerRanks.put(rank, new ArrayList<>());
                playerRanks.get(rank).add(player);
                continue;
            }
            // Otherwise default to OP
            playerRanks.get(defaultRank).add(player);
        }

        if (playerRanks.get(defaultRank).isEmpty())
            playerRanks.remove(defaultRank);

        final int max = Bukkit.getMaxPlayers();

        final Comparator<Player> byDisplayOrder = plugin.ranks().byDisplayOrder();

        final List<String> titleListings = playerTitles.keySet()
            .stream()
            .sorted()
            .map(title -> formatListing(title.getName(), playerTitles.get(title), byDisplayOrder))
            .toList();

        final List<String> rankListings = plugin.ranks().getCustomRanks()
            .values()
            .stream()
            .sorted((r1, r2) -> Integer.compare(r2.getLevel(), r1.getLevel())) // Sort in reverse level order, highest ranks listed first
            .filter(playerRanks::containsKey)
            .map(rank -> formatListing(rank.getName(), playerRanks.get(rank), byDisplayOrder))
            .toList();

        final List<String> playerListings = Stream.concat(titleListings.stream(), rankListings.stream())
            .toList();

        return String.format("There are %s/%s players online.\n\n%s",
            players.size(),
            max,
            String.join("\n", playerListings));
    }

    /**
     * The players matching {@code membership} as a single group, for the filtered Discord list.
     * Vanished admins are left out of both the group and the count unless {@code includeVanished}.
     */
    public static String buildFilteredList(final String groupName, final Predicate<Player> membership,
                                           final boolean includeVanished)
    {
        final FreedomPlugin plugin = PluginProvider.get();
        final List<Player> listed = listedPlayers(includeVanished);

        final List<Player> members = listed.stream()
                                           .filter(membership)
                                           .toList();

        return String.format("There are %s/%s players online.\n\n%s",
            listed.size(),
            Bukkit.getMaxPlayers(),
            formatListing(groupName, members, plugin.ranks().byDisplayOrder()));
    }

    public static boolean isFamous(final Player player)
    {
        return ConfigEntry.FAMOUS_PLAYERS.getList().contains(player.getName().toLowerCase());
    }

    /**
     * Everyone online, leaving out vanished admins unless {@code includeVanished}.
     */
    private static List<Player> listedPlayers(final boolean includeVanished)
    {
        final FreedomPlugin plugin = PluginProvider.get();

        return Bukkit.getOnlinePlayers()
                     .stream()
                     .filter(player -> includeVanished || plugin == null || !plugin.vanish().isVanished(player))
                     .map(Player.class::cast)
                     .toList();
    }

    /**
     * {@code player}'s name, marked if they're vanished. Only lists that include vanished admins
     * reach here with one, and only admins read those.
     */
    private static String listedName(final FreedomPlugin plugin, final Player player)
    {
        return plugin != null && plugin.vanish().isVanished(player)
                ? String.format("%s (vanished)", player.getName())
                : player.getName();
    }

    private static String formatListing(final String groupName, final List<Player> members, final Comparator<Player> order)
    {
        final FreedomPlugin plugin = PluginProvider.get();
        final List<String> names = members.stream()
                                          .sorted(order)
                                          .map(player -> listedName(plugin, player))
                                          .toList();

        return String.format("%ss (%s): %s", groupName, names.size(), names.isEmpty() ? "None" : String.join(", ", names));
    }
}
