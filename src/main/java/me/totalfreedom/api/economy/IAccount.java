package me.totalfreedom.api.economy;

import java.util.Optional;

/**
 * A balance of coins with an owner. Every holder of coins in the economy is one of these, and
 * {@link IEconomy#transfer(IAccount, IAccount, long, long)} accepts nothing else, so moving coins
 * is always the same call whether it is a player paying a player, a player saving, or one bank
 * paying another.
 * <p>
 * An account can be read from anywhere but only changed by {@code transfer} (or, for new coins,
 * {@link IBank#mint(long)}), so tax and saving happen in one place.
 */
public interface IAccount
{
    long balance();

    AccountKind kind();

    IAccountOwner owner();

    /**
     * @return The bank this account is held at, which is empty for a {@link AccountKind#WALLET}.
     * A {@link AccountKind#RESERVE} is held at its own bank.
     */
    Optional<IBank> bank();
}
