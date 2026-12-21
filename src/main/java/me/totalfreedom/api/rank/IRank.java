package me.totalfreedom.api.rank;

import java.util.Set;

import me.totalfreedom.api.display.Displayable;

/**
 * A read-only view of a configured rank.
 */
public interface IRank extends Displayable
{
    String getId();

    int getLevel();

    String getDeterminer();

    String getAbbreviation();

    String getPrefix();

    /**
     * @return The id of the rank this one inherits from, or {@code null} if it doesn't.
     */
    String getInheritFrom();

    /**
     * @return The nodes granted to this rank directly, without inherited ones.
     */
    Set<String> getPermissions();

    /**
     * @return Every node this rank grants, including inherited ones.
     */
    Set<String> getResolvedPermissions();

    Set<RankRole> getRoles();

    boolean hasRole(RankRole role);
}
