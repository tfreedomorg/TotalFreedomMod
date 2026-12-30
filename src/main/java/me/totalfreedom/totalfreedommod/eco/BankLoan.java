package me.totalfreedom.totalfreedommod.eco;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.LongStream;

import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.ILoan;

final class BankLoan implements ILoan
{
    private final UUID id;
    private final Bank lender;
    private final UUID borrowerUuid;
    private final String borrowerName;
    private final long principal;
    private final int interestRate;
    private final Interval interval;
    private final int installments;
    private final long issuedAt;
    private final long totalOwed;

    private volatile long paid;
    private volatile long fees;
    private volatile int penalizedInstallments;

    BankLoan(final Bank lender, final IEcoPlayer borrower, final long principal, final int interestRate,
             final Interval interval, final int installments, final long totalOwed)
    {
        this.id = UUID.randomUUID();
        this.lender = lender;
        this.borrowerUuid = borrower.uuid();
        this.borrowerName = borrower.name();
        this.principal = principal;
        this.interestRate = interestRate;
        this.interval = interval;
        this.installments = installments;
        this.issuedAt = Instant.now().getEpochSecond();
        this.totalOwed = totalOwed;
        this.paid = 0;
        this.fees = 0;
        this.penalizedInstallments = 0;
    }

    BankLoan(final LoanData data, final Bank lender)
    {
        this.id = UUID.fromString(data.id());
        this.lender = lender;
        this.borrowerUuid = UUID.fromString(data.borrowerUuid());
        this.borrowerName = data.borrowerName();
        this.principal = data.principal();
        this.interestRate = data.interestRate();
        this.interval = Interval.valueOf(data.interval());
        this.installments = data.installments();
        this.issuedAt = data.issuedAt();
        this.totalOwed = data.totalOwed();
        this.paid = data.paid();
        this.fees = data.fees();
        this.penalizedInstallments = data.penalizedInstallments();
    }

    @Override
    public UUID id()
    {
        return this.id;
    }

    @Override
    public IBank lender()
    {
        return this.lender;
    }

    @Override
    public UUID borrowerUuid()
    {
        return this.borrowerUuid;
    }

    @Override
    public String borrowerName()
    {
        return this.borrowerName;
    }

    @Override
    public long principal()
    {
        return this.principal;
    }

    @Override
    public int interestRate()
    {
        return this.interestRate;
    }

    @Override
    public Interval interval()
    {
        return this.interval;
    }

    @Override
    public int installments()
    {
        return this.installments;
    }

    @Override
    public long issuedAt()
    {
        return this.issuedAt;
    }

    @Override
    public long totalOwed()
    {
        return this.totalOwed;
    }

    @Override
    public long paid()
    {
        return this.paid;
    }
    @Override
    public long fees()
    {
        return this.fees;
    }


    /**
     * Installments are equal shares of the total, and the share that has come due is worked out
     * exactly rather than rounded per installment, so the last one lands on the total to the coin.
     * Late fees are due the moment they are charged, on top of the installments.
     */
    @Override
    public long amountDue()
    {
        final long installmentsDue = Math.min(installments, elapsedIntervals());

        return Math.max(0, scheduledThrough(installmentsDue) + fees - paid);
    }

    @Override
    public long nextDueAt()
    {
        if (isSettled())
            return 0;

        return issuedAt + Math.min(installments, elapsedIntervals() + 1) * interval.seconds();
    }

    /**
     * Charges the late fee for every installment that has come due and is still not covered, once
     * each. Money paid goes to fees first, so what is left over is what counts toward the
     * installments. Charging a fee lowers that leftover, which can make an installment that was
     * covered look uncovered on the next pass, so {@code penalizedInstallments} remembers how far
     * fees have already been charged and nothing is ever charged for twice.
     *
     * @return The coins of late fees just added, 0 if nothing was missed.
     */
    long assessOverdueFees()
    {
        final long installmentsDue = Math.min(installments, elapsedIntervals());
        final long coveredByPayments = Math.max(0, paid - fees);

        final long firstUncovered = LongStream.rangeClosed(1, installmentsDue)
                                              .filter(installment -> scheduledThrough(installment) > coveredByPayments)
                                              .findFirst()
                                              .orElse(installmentsDue + 1);

        final long newlyMissed = installmentsDue - Math.max(penalizedInstallments, firstUncovered - 1);
        if (newlyMissed <= 0)
            return 0;

        final long added = newlyMissed * overdueFee();
        this.fees += added;
        this.penalizedInstallments = (int) installmentsDue;

        return added;
    }

    /**
     * The late fee for one missed installment: {@link ILoan#OVERDUE_FEE_PERCENT} percent of the
     * total owed, never less than 1 coin. Split into whole hundreds and a remainder so a huge
     * total cannot overflow.
     */
    private long overdueFee()
    {
        final long percentOfWhole = totalOwed / 100 * OVERDUE_FEE_PERCENT;
        final long percentOfRemainder = totalOwed % 100 * OVERDUE_FEE_PERCENT / 100;

        return Math.max(1, percentOfWhole + percentOfRemainder);
    }

    /**
     * @return What the schedule alone says is owed once {@code installmentCount} installments have
     * come due, not counting late fees.
     */
    private long scheduledThrough(final long installmentCount)
    {
        final long quotient = totalOwed / installments;
        final long remainder = totalOwed % installments;

        return quotient * installmentCount + remainder * installmentCount / installments;
    }

    void addPaid(final long amount)
    {
        this.paid += amount;
    }

    void reconcileFrom(final LoanData data)
    {
        this.paid = Math.max(this.paid, data.paid());
        this.fees = Math.max(this.fees, data.fees());
        this.penalizedInstallments = Math.max(this.penalizedInstallments, data.penalizedInstallments());
    }

    LoanData snapshot()
    {
        return new LoanData(id.toString(), lender.id(), borrowerUuid.toString(), borrowerName, principal,
                interestRate, interval.name(), installments, issuedAt, totalOwed, paid, fees, penalizedInstallments);
    }

    private long elapsedIntervals()
    {
        return Math.max(0, (Instant.now().getEpochSecond() - issuedAt) / interval.seconds());
    }
}
