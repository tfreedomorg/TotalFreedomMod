package me.totalfreedom.totalfreedommod.eco;

import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.ILoan;
import me.totalfreedom.api.economy.TStatus;

public class BankLoan implements ILoan
{
    private final IBank lender;
    private final IEcoPlayer borrower;
    private final long principal;
    private final int interestRate;
    private final Interval paymentInterval;
    private final TStatus status;

    BankLoan(final EcoManager manager, final IBank lender, final IEcoPlayer borrower, final long principal,
             final int interestRate, final Interval paymentInterval)
    {
        this.lender = lender;
        this.borrower = borrower;
        this.principal = principal;
        this.interestRate = interestRate;
        this.paymentInterval = paymentInterval;
        this.status = manager.transfer(lender.reserve(), borrower.checking(), principal, 0).status();
    }

    @Override
    public IBank lender()
    {
        return this.lender;
    }

    @Override
    public IEcoPlayer borrower()
    {
        return this.borrower;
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
    public Interval payInterval()
    {
        return this.paymentInterval;
    }

    @Override
    public TStatus status()
    {
        return this.status;
    }
}
