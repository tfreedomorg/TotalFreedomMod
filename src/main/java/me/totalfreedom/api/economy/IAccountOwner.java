package me.totalfreedom.api.economy;

/**
 * Whoever an {@link IAccount} belongs to: an {@link IEcoPlayer} or an {@link IBank}.
 */
public interface IAccountOwner
{
    /**
     * @return A name suitable for showing to people, such as a player's username or a bank's name.
     */
    String name();
}
