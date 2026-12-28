package me.totalfreedom.api.economy;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.bukkit.entity.Player;

/**
 * Entry point to the economy: who has accounts, which banks exist, and the one way coins move.
 */
public interface IEconomy
{
    /**
     * @return The server bank. It always exists, can mint coins, and receives every tax.
     */
    IBank serverBank();

    /**
     * Creates a private bank, for example a kingdom's. It starts with an empty reserve, is saved
     * straight away, and cannot mint.
     *
     * @param id a unique identifier of 1 to 16 characters from {@code a-z}, {@code 0-9} and {@code _}
     * (upper case is lowered)
     * @param name what the bank is called to people, at most 64 characters
     * @throws IllegalArgumentException if the id or name is not valid, or a bank with that id exists
     */
    IBank createBank(String id, String name);

    Optional<IBank> bank(String id);

    /**
     * @return Every bank, including the server bank.
     */
    Collection<IBank> banks();

    /**
     * @return {@code player}'s {@link IEcoPlayer}, loading it from storage if necessary. May not return null.
     */
    IEcoPlayer player(Player player);

    /**
     * @return The {@link IEcoPlayer} with this UUID, if they are loaded (online).
     */
    Optional<IEcoPlayer> player(UUID uuid);

    /**
     * @return Every currently loaded (online) player's economy data.
     */
    Collection<IEcoPlayer> players();

    /**
     * Moves {@code amount} coins from {@code from} to {@code to}. This is the only way coins
     * change hands, and it works between any two accounts: wallets, checking, savings, or the
     * reserves of two banks.
     * <p>
     * {@code from} is debited {@code amount}. {@code to} is credited {@code amount - tax}, and the
     * remaining {@code tax} goes to the {@link #serverBank() server bank's} reserve. The whole
     * transfer either happens or changes nothing, and on success every account involved is queued
     * for saving.
     * <p>
     * The result's status is {@link TStatus#INVALID_AMOUNT} for an amount that is not positive or a
     * tax outside {@code 0..amount}, {@link TStatus#INSUFFICIENT_FUNDS} if {@code from} cannot cover
     * the amount, and {@link TStatus#BALANCE_LIMIT} if a credit would overflow a balance.
     *
     * @param tax the part of {@code amount} diverted to the server bank, or 0 for none
     */
    TransferResult transfer(IAccount from, IAccount to, long amount, long tax);
}
