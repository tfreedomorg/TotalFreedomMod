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
     * @return Every loan {@code borrower} has not yet fully repaid.
     */
    Collection<ILoan> loans(IEcoPlayer borrower);

    /**
     * Pays {@code amount} of {@code loan} early out of the borrower's checking account into the
     * lending bank's reserve. Money goes to late fees first, then to the installments, and an
     * amount over what is still owed is cut down to what is owed. Whatever is paid ahead counts
     * toward installments that have not come due yet.
     *
     * @return The transfer that was made, whose {@link TransferResult#amount()} is what was actually
     * paid, or one with a failed status and nothing changed. A repayment that clears the loan
     * removes it from {@link #loans(IEcoPlayer)}.
     * @throws IllegalArgumentException if the loan is not one this economy has on record, or its
     * borrower is not loaded
     */
    TransferResult repay(ILoan loan, long amount);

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
     * A savings account only exchanges coins with its own owner's checking account; any other transfer
     * to or from one changes nothing and returns {@link TStatus#NOT_PERMITTED}.
     * <p>
     * What a player has donated to the server bank pays their tax first: that part comes off what
     * they are counted as having donated and stays with {@code to}, and the result's tax is only the
     * rest.
     * <p>
     * The result's status is {@link TStatus#INVALID_AMOUNT} for an amount that is not positive or a
     * tax outside {@code 0..amount}, {@link TStatus#INSUFFICIENT_FUNDS} if {@code from} cannot cover
     * the amount, and {@link TStatus#BALANCE_LIMIT} if a credit would overflow a balance.
     *
     * @param tax the part of {@code amount} diverted to the server bank, or 0 for none
     */
    TransferResult transfer(IAccount from, IAccount to, long amount, long tax);

    /**
     * Moves {@code amount} coins from {@code donor}'s checking account into the server bank's reserve
     * and counts them as donated. What has been donated pays later taxes, see
     * {@link #collectTax(IAccount, long)} and {@link #transfer(IAccount, IAccount, long, long)}.
     *
     * @return The transfer that was made, or one with a failed status and nothing changed.
     */
    TransferResult donate(IEcoPlayer donor, long amount);

    /**
     * Takes a tax of {@code amount} coins from {@code from} for the server bank. What its owner is
     * counted as having donated pays as much of it as it can and drops by that much, and only the
     * rest is taken in coins.
     *
     * @return The transfer that was made. Its {@link TransferResult#amount()} is the coins actually
     * taken, which is 0 on success when donations covered all of the tax.
     */
    TransferResult collectTax(IAccount from, long amount);

    /**
     * Adds {@code amount} to what {@code player} is shown as having spent in the shop, or takes it
     * off for a negative amount such as a refund. This is bookkeeping only: it never moves coins, so
     * the purchase itself must still be made with {@link #transfer(IAccount, IAccount, long, long)}.
     * The total never goes below 0.
     */
    void recordShopSpending(IEcoPlayer player, long amount);
}
