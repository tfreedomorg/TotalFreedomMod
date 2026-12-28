package me.totalfreedom.totalfreedommod.eco;

import java.time.Instant;

import me.totalfreedom.api.economy.AccountKind;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.ILoan;
import me.totalfreedom.api.economy.ILoan.Interval;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.api.economy.TransferResult;

final class Bank implements IBank
{
    private static final long MINT_WINDOW_SECONDS = 24L * 60L * 60L;

    private final EcoManager ecoManager;
    private final String id;
    private final long mintLimit;
    private final Account reserve;

    private volatile String name;
    private volatile int apyBasisPoints;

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
    public ILoan lend(final IEcoPlayer borrower, final long amount, final int interestRate, final Interval interval)
    {
        return new BankLoan(ecoManager, this, borrower, amount, interestRate, interval);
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

    EcoBankData snapshot()
    {
        synchronized (ecoManager)
        {
            return new EcoBankData(id, name, reserve.balance(), apyBasisPoints, mintWindowStart, mintedInWindow);
        }
    }

    /**
     * Folds freshly-loaded storage into the live bank while keeping whatever changed since the
     * last time storage was read, so a bank that was used before the database connected loses nothing.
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
            apyBasisPoints = data.apyBasisPoints();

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
