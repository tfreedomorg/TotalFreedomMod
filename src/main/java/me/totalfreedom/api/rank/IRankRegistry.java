package me.totalfreedom.api.rank;

import java.util.Optional;

import org.bukkit.command.CommandSender;

/**
 * The single place that answers "what rank is this?" and "what rank does this permission need?".
 */
public interface IRankRegistry
{
    /**
     * Rebuilds the permission index from the current rank map. Call after ranks are loaded or after
     * inheritance is re-resolved, on the main thread.
     */
    void reindex();

    /**
     * The rank registered under {@code id}, if any.
     */
    Optional<? extends IRank> byId(String id);

    /**
     * The rank filling {@code role}, preferring one that declares it in {@code ranks.json} and
     * otherwise deriving it from the shape of the registry.
     */
    Optional<? extends IRank> byRole(RankRole role);

    /**
     * The rank every unplaceable sender falls back to.
     */
    Optional<? extends IRank> floor();

    /**
     * The least privileged rank that grants {@code permission}. Empty when no rank grants it,
     * meaning the node is unreachable. This picks a rank to assign; it is not an access check.
     */
    Optional<? extends IRank> requiredFor(String permission);

    /**
     * The rank {@code sender} acts at, falling back to {@link #floor()} when it cannot be placed.
     */
    Optional<? extends IRank> forSender(CommandSender sender);
}
