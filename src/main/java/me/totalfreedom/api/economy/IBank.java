package me.totalfreedom.api.economy;

import java.util.Collection;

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
     * The highest rate {@link #setApyBasisPoints(int)} accepts, which is 1000%.
     */
    int MAXIMUM_APY_BASIS_POINTS = 100_000;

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

    /**
     * @return The yearly rate savers held at this bank earn, in hundredths of a percent, so 500 is 5%.
     * Interest compounds continuously from the time elapsed, is paid out of this bank's
     * {@link #reserve()}, and is skipped for whatever the reserve cannot cover.
     */
    int apyBasisPoints();

    /**
     * @param basisPoints the new rate, from 0 (no interest) to {@link #MAXIMUM_APY_BASIS_POINTS}
     * @throws IllegalArgumentException if the rate is outside that range
     */
    void setApyBasisPoints(int basisPoints);

    /**
     * Pays {@code principal} coins from this bank's reserve into {@code borrower}'s checking account
     * and records the loan. The total owed is the principal plus {@code interestRate} percent of it,
     * split into {@code installments} equal parts, one falling due every {@code interval}.
     * <p>
     * Nothing is paid out, and the status is {@link TStatus#ACTIVE_LOAN}, if the borrower still owes on a loan.
     *
     * @throws IllegalArgumentException if the rate is not within 0 and {@link ILoan#MAXIMUM_INTEREST_RATE},
     * or the installments are not within 1 and {@link ILoan#MAXIMUM_INSTALLMENTS}
     */
    LoanResult lend(final IEcoPlayer borrower, final long principal, final int interestRate, final Interval interval, final int installments);

    /**
     * @return Every loan this bank has paid out that is not fully repaid.
     */
    Collection<ILoan> loans();
}
