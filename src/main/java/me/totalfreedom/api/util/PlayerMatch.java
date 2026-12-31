package me.totalfreedom.api.util;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.totalfreedom.api.vanish.IVanishService;

/**
 * Finds the online player someone meant by part of a username.
 */
public final class PlayerMatch
{
    private PlayerMatch() {}

    /**
     * @return The online player with exactly this name, ignoring case. Failing that, the best fuzzy
     * match among the players {@code viewer} can see: names containing {@code query} come before
     * names that only have its letters in order, then {@link FuzzyMatch}'s ranking applies, then
     * the alphabet.
     */
    public static Optional<Player> find(final IVanishService vanish, final CommandSender viewer, final String query)
    {
        if (query.isEmpty())
            return Optional.empty();

        return Optional.ofNullable(Bukkit.getPlayerExact(query))
                       .or(() -> closest(vanish.visiblePlayersFor(viewer), query));
    }

    private static Optional<Player> closest(final List<Player> players, final String query)
    {
        final Map<String, Player> byName = players.stream()
                                                  .collect(Collectors.toMap(Player::getName,
                                                          Function.identity(),
                                                          (first, second) -> first,
                                                          () -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER)));
        final String lowered = query.toLowerCase(Locale.ROOT);
        final Comparator<String> containingFirst =
                Comparator.comparing(name -> !name.toLowerCase(Locale.ROOT).contains(lowered));

        return FuzzyMatch.filter(List.copyOf(byName.keySet()), query)
                         .stream()
                         .sorted(containingFirst)
                         .findFirst()
                         .map(byName::get);
    }
}
