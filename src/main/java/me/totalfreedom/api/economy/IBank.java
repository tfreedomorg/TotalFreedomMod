package me.totalfreedom.api.economy;

import me.totalfreedom.api.economy.ILoan.Interval;

/**
 * Holds coins in its {@link #reserve()} and lends them out.
 * <p>
 * There is one server bank, which everything else answers to: it is the only bank that can
 * {@link #mint(long)} coins, and it receives every tax. Other banks, such as a kingdom's private
 * one, are made with {@link IEconomy#createBank(String, String)} and only ever hold coins that were
 * transferred to them.
 */
public interface IBank extends IAccountOwner
{
    /**
     * @return A short, unique, lowercase identifier for this bank.
     */
    String id();

    /**
     * @return The coins this bank holds. Loans are paid from it and repayments and tax land in it.
     */
    IAccount reserve();

    /**
     * Creates {@code amount} new coins in this bank's reserve.
     * <p>
     * A bank can only mint {@link #mintLimit()} coins in any one 24 hour window, which opens at the
     * first mint after the previous window ended. A mint that would pass the limit changes nothing
     * and returns {@link TStatus#MINT_LIMIT}.
     */
    TransferResult mint(final long amount);

    /**
     * @return The most coins this bank may mint in one 24 hour window. Only the server bank can
     * mint, so this is 0 for every other bank.
     */
    long mintLimit();

    /**
     * @return How many more coins can be minted before the current window ends. This is
     * {@link #mintLimit()} when no window is open.
     */
    long mintRemaining();

    ILoan lend(final IEcoPlayer borrower, final long amount, final int interestRate, final Interval interval);
}
