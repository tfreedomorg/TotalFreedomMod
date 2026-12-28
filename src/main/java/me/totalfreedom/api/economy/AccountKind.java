package me.totalfreedom.api.economy;

/**
 * What an {@link IAccount} is for.
 */
public enum AccountKind
{
    /** Coins a player carries. This is what players spend. */
    WALLET,
    /** A player's everyday balance at the server bank. */
    CHECKING,
    /** A player's balance at the server bank that earns interest. */
    SAVINGS,
    /** The coins a bank itself holds. Every bank has exactly one. */
    RESERVE
}
