package me.totalfreedom.totalfreedommod.eco;

import java.time.Instant;
import java.util.Collection;

import me.totalfreedom.api.economy.AccountKind;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.ILoan;
import me.totalfreedom.api.economy.ILoan.Interval;
import me.totalfreedom.api.economy.LoanResult;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.api.economy.TransferResult;

final class Bank implements IBank
{
    private static final long MINT_WINDOW_SECONDS = 24L * 60L * 60L;
    private static final double SECONDS_PER_YEAR = 365.25 * 24 * 60 * 60;

    private final EcoManager ecoManager;
    private final String id;
    private final long mintLimit;
    private final Account reserve;

    private volatile String name;
    private volatile int apyBasisPoints;
    private volatile int previousApyBasisPoints;
    private volatile long apyChangedAt;

    /**
     * Unix timestamp (seconds) at which the current mint window opened, or 0 if none has.
     * Guarded by {@code ecoManager}, the same lock a transfer holds.
     */
    private long mintWindowStart;
    private long mintedInWindow;

    /**
     * What storage last held for this bank, or {@code null} if it has never been saved.
     */
    private volatile EcoBankData persisted;

    /**
     * Whether storage has been read for this bank. Until it has, saving is held back so a bank
     * that started before the database connected cannot overwrite real balances with empty ones.
     */
    private volatile boolean loaded;

    /**
     * @param loaded true for a bank that did not exist before now, so there is no stored state to wait for
     */
    Bank(final EcoManager ecoManager, final String id, final String name, final long mintLimit, final boolean loaded)
    {
        this.ecoManager = ecoManager;
        this.id = id;
        this.name = name;
        this.mintLimit = mintLimit;
        this.reserve = new Account(this, AccountKind.RESERVE, this, 0);
        this.loaded = loaded;
    }

    @Override
    public String id()
    {
        return this.id;
    }

    @Override
    public String name()
    {
        return this.name;
    }

    @Override
    public IAccount reserve()
    {
        return this.reserve;
    }

    @Override
    public LoanResult lend(final IEcoPlayer borrower, final long principal, final int interestRate, final Interval interval, final int installments)
    {
        return ecoManager.issueLoan(this, borrower, principal, interestRate, interval, installments);
    }

    @Override
    public Collection<ILoan> loans()
    {
        return ecoManager.loansOf(this);
    }

    @Override
    public TransferResult mint(final long amount)
    {
        if (amount <= 0)
            return new TransferResult(reserve, reserve, amount, 0, TStatus.INVALID_AMOUNT);

        synchronized (ecoManager)
        {
            final long now = Instant.now().getEpochSecond();
            final boolean windowOpen = isMintWindowOpen(now);
            final long alreadyMinted = windowOpen ? mintedInWindow : 0;

            if (amount > mintLimit - alreadyMinted)
                return new TransferResult(reserve, reserve, amount, 0, TStatus.MINT_LIMIT);

            if (reserve.balance() > Long.MAX_VALUE - amount)
                return new TransferResult(reserve, reserve, amount, 0, TStatus.BALANCE_LIMIT);

            if (!windowOpen)
                mintWindowStart = now;

            mintedInWindow = alreadyMinted + amount;
            reserve.setBalance(reserve.balance() + amount);
            ecoManager.saveBank(this);

            return new TransferResult(reserve, reserve, amount, 0, TStatus.SUCCESS);
        }
    }

    @Override
    public long mintLimit()
    {
        return mintLimit;
    }

    @Override
    public long mintRemaining()
    {
        synchronized (ecoManager)
        {
            return isMintWindowOpen(Instant.now().getEpochSecond()) ? mintLimit - mintedInWindow : mintLimit;
        }
    }

    @Override
    public int apyBasisPoints()
    {
        return apyBasisPoints;
    }

    @Override
    public void setApyBasisPoints(final int basisPoints)
    {
        if (basisPoints < 0 || basisPoints > MAXIMUM_APY_BASIS_POINTS)
            throw new IllegalArgumentException(String.format("An APY must be between 0 and %d basis points.", MAXIMUM_APY_BASIS_POINTS));

        ecoManager.accrueLoadedPlayers();
        if (basisPoints != apyBasisPoints)
        {
            previousApyBasisPoints = apyBasisPoints;
            apyChangedAt = Instant.now().getEpochSecond();
            apyBasisPoints = basisPoints;
        }

        ecoManager.saveBank(this);
    }

    /**
     * The interest {@code balance} earns between {@code fromSeconds} and {@code toSeconds} (unix
     * timestamps), rounded down to a whole coin. Compounding is continuous in time, so paying it
     * out in one go or in many smaller passes comes to the same amount.
     * <p>
     * Online savers are paid up before a rate changes, but a saver who was away is not, so when the
     * rate changed inside their window the stretch before the change earns the old rate and only the
     * rest earns the new one. Only the most recent change is remembered, so someone away across
     * two changes has the stretch before the first one paid at the middle rate.
     */
    long interestFor(final long balance, final long fromSeconds, final long toSeconds)
    {
        if (balance <= 0 || toSeconds <= fromSeconds)
            return 0;

        final long changedAt = Math.min(Math.max(apyChangedAt, fromSeconds), toSeconds);
        final double growth = growthOver(previousApyBasisPoints, changedAt - fromSeconds)
                * growthOver(apyBasisPoints, toSeconds - changedAt);
        final double earned = balance * (growth - 1.0);

        return earned >= Long.MAX_VALUE ? Long.MAX_VALUE : (long) earned;
    }

    private double growthOver(final int basisPoints, final long elapsedSeconds)
    {
        return Math.pow(1.0 + basisPoints / 10_000.0, elapsedSeconds / SECONDS_PER_YEAR);
    }

    EcoBankData snapshot()
    {
        synchronized (ecoManager)
        {
            return new EcoBankData(id, name, reserve.balance(), apyBasisPoints, mintWindowStart, mintedInWindow,
                    previousApyBasisPoints, apyChangedAt);
        }
    }

    /**
     * Folds freshly-loaded storage into the live bank while keeping whatever changed since the
     * last time storage was read, so a bank that was used before the database connected loses nothing.
     * The rate comes from storage unless it was changed here more recently than storage knows of.
     */
    void reconcile(final EcoBankData data)
    {
        synchronized (ecoManager)
        {
            final EcoBankData previous = persisted;
            final long reserveDelta = reserve.balance() - (previous == null ? 0 : previous.reserve());
            reserve.setBalance(data.reserve() + reserveDelta);

            if (!data.name().isBlank())
                name = data.name();
            if (data.apyChangedAt() >= apyChangedAt)
            {
                apyBasisPoints = data.apyBasisPoints();
                previousApyBasisPoints = data.previousApyBasisPoints();
                apyChangedAt = data.apyChangedAt();
            }

            if (data.mintWindowStart() > mintWindowStart)
            {
                mintWindowStart = data.mintWindowStart();
                mintedInWindow = data.mintedInWindow();
            }
            else if (data.mintWindowStart() == mintWindowStart)
                mintedInWindow = Math.max(mintedInWindow, data.mintedInWindow());

            persisted = data;
            loaded = true;
        }
    }

    EcoBankData persisted()
    {
        return persisted;
    }

    void markPersisted(final EcoBankData data)
    {
        persisted = data;
        loaded = true;
    }

    boolean loaded()
    {
        return loaded;
    }

    /**
     * A window is open from its start timestamp until exactly 24 hours after it.
     */
    private boolean isMintWindowOpen(final long nowEpochSeconds)
    {
        return mintWindowStart != 0 && nowEpochSeconds < mintWindowStart + MINT_WINDOW_SECONDS;
    }
}
