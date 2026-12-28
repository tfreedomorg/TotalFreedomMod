package me.totalfreedom.api.economy;

import java.util.UUID;

/**
 * A loan a bank has paid out, to be repaid in equal installments.
 * <p>
 * The borrower owes {@link #totalOwed()}, which is the principal plus a flat {@link #interestRate()}
 * percent of it, and one installment of it falls due every {@link #interval()}, starting one interval
 * after {@link #issuedAt()}. The economy collects what is due from the borrower's checking account,
 * on every interest pass while they are online and when they next join if they were not. If checking
 * cannot cover what is due, it takes what is there and the rest stays due until it can be collected.
 * <p>
 * An installment that has come due and is not covered adds a late fee of {@link #OVERDUE_FEE_PERCENT}
 * percent of {@link #totalOwed()}, once per missed installment. Fees are owed on top of the loan and
 * are paid off before the installments they were charged for. A player can only have one loan that
 * is not fully repaid at a time.
 */
public interface ILoan
{
    /**
     * The most interest, as a percent of the principal, a loan can charge.
     */
    int MAXIMUM_INTEREST_RATE = 100;

    /**
     * The most installments a loan can be split into.
     */
    int MAXIMUM_INSTALLMENTS = 100;

    /**
     * The late fee for each missed installment, as a percent of {@link #totalOwed()}.
     */
    int OVERDUE_FEE_PERCENT = 5;

    UUID id();

    IBank lender();

    UUID borrowerUuid();

    String borrowerName();

    long principal();

    int interestRate();

    Interval interval();

    int installments();

    /**
     * @return Unix timestamp (seconds) at which the loan was paid out.
     */
    long issuedAt();

    /**
     * @return The principal plus its interest, which is everything the borrower has to pay back.
     */
    long totalOwed();

    long paid();

    /**
     * @return Every coin of late fees charged so far. They are owed on top of {@link #totalOwed()}.
     */
    long fees();

    default long remaining()
    {
        return totalOwed() + fees() - paid();
    }

    /**
     * @return How much of the loan, late fees included, has come due by now and has not been paid yet. This is 0 when the
     * borrower is up to date.
     */
    long amountDue();

    /**
     * @return Unix timestamp (seconds) of the next installment, or 0 once the loan is paid off.
     */
    long nextDueAt();

    default boolean isOverdue()
    {
        return amountDue() > 0;
    }

    default boolean isSettled()
    {
        return remaining() <= 0;
    }

    public static enum Interval
    {
        DAILY(24L * 60 * 60),
        WEEKLY(7L * 24 * 60 * 60),
        BIWEEKLY(14L * 24 * 60 * 60),
        MONTHLY(30L * 24 * 60 * 60),
        QUARTERLY(90L * 24 * 60 * 60),
        SEMIANNUAL(182L * 24 * 60 * 60),
        ANNUAL(365L * 24 * 60 * 60);

        private final long seconds;

        Interval(final long seconds)
        {
            this.seconds = seconds;
        }

        public long seconds()
        {
            return seconds;
        }
    }
}
