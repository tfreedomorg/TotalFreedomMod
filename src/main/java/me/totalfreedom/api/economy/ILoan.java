package me.totalfreedom.api.economy;

public interface ILoan
{
    IBank lender();

    IEcoPlayer borrower();

    long principal();

    int interestRate();

    Interval payInterval();

    /**
     * @return {@link TStatus#SUCCESS} if the loan was paid out, otherwise why it was not.
     */
    TStatus status();

    public static enum Interval
    {
        DAILY,
        WEEKLY,
        BIWEEKLY,
        MONTHLY,
        QUARTERLY,
        SEMIANNUAL,
        ANNUAL;
    }
}
