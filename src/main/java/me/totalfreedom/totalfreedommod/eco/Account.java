package me.totalfreedom.totalfreedommod.eco;

import java.util.Optional;

import me.totalfreedom.api.economy.AccountKind;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IAccountOwner;
import me.totalfreedom.api.economy.IBank;

/**
 * The one account type this plugin hands out. Its balance can only be written from this package,
 * which in practice means {@link EcoManager#transfer}, {@link Bank#mint} and snapshot reconciling.
 */
final class Account implements IAccount
{
    private final IAccountOwner owner;
    private final AccountKind kind;
    private final IBank bank;

    private volatile long balance;

    /**
     * @param bank the bank this account is held at, or {@code null} for a wallet
     */
    Account(final IAccountOwner owner, final AccountKind kind, final IBank bank, final long initialBalance)
    {
        this.owner = owner;
        this.kind = kind;
        this.bank = bank;
        this.balance = initialBalance;
    }

    @Override
    public long balance()
    {
        return this.balance;
    }

    @Override
    public AccountKind kind()
    {
        return this.kind;
    }

    @Override
    public IAccountOwner owner()
    {
        return this.owner;
    }

    @Override
    public Optional<IBank> bank()
    {
        return Optional.ofNullable(this.bank);
    }

    void setBalance(final long balance)
    {
        this.balance = balance;
    }

    /**
     * @return The player whose saved data changes when this balance does, if this is a player's account.
     */
    Optional<EcoPlayer> player()
    {
        return owner instanceof EcoPlayer ecoPlayer ? Optional.of(ecoPlayer) : Optional.empty();
    }
}
