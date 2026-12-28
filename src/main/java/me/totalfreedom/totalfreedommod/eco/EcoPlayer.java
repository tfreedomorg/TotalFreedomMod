package me.totalfreedom.totalfreedommod.eco;

import java.util.Optional;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import me.totalfreedom.api.economy.AccountKind;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;

public final class EcoPlayer implements IEcoPlayer
{
    private final String name;
    private final UUID uuid;
    private final Account wallet;
    private final Account checking;
    private final Account savings;
    private volatile EcoPlayerData persistedSnapshot;
    private volatile boolean storageLoaded;

    /**
     * @param bank the bank this player's checking and savings are held at
     */
    EcoPlayer(final String name, final UUID uuid, final IBank bank, final long walletBalance, final long checkingBalance,
              final long savingsBalance, final boolean storageLoaded)
    {
        this.name = name;
        this.uuid = uuid;
        this.wallet = new Account(this, AccountKind.WALLET, null, walletBalance);
        this.checking = new Account(this, AccountKind.CHECKING, bank, checkingBalance);
        this.savings = new Account(this, AccountKind.SAVINGS, bank, savingsBalance);
        this.persistedSnapshot = new EcoPlayerData(name, uuid, walletBalance, checkingBalance, savingsBalance);
        this.storageLoaded = storageLoaded;
    }

    /**
     * Reconciles a newly-loaded snapshot while retaining balance changes made before storage
     * became available.
     */
    void reconcileSnapshot(final EcoPlayerData data)
    {
        final EcoPlayerData previous = persistedSnapshot;
        final long walletDelta = wallet.balance() - previous.walletBalance();
        final long checkingDelta = checking.balance() - previous.checkingBalance();
        final long savingsDelta = savings.balance() - previous.savingsBalance();

        wallet.setBalance(data.walletBalance() + walletDelta);
        checking.setBalance(data.checkingBalance() + checkingDelta);
        savings.setBalance(data.savingsBalance() + savingsDelta);
        persistedSnapshot = data;
        storageLoaded = true;
    }

    boolean storageLoaded()
    {
        return storageLoaded;
    }

    boolean hasBalanceChanges(final EcoPlayerData snapshot)
    {
        final EcoPlayerData persisted = persistedSnapshot;
        return snapshot.walletBalance() != persisted.walletBalance()
                || snapshot.checkingBalance() != persisted.checkingBalance()
                || snapshot.savingsBalance() != persisted.savingsBalance();
    }

    void markPersisted(final EcoPlayerData snapshot)
    {
        persistedSnapshot = snapshot;
        storageLoaded = true;
    }

    EcoPlayerData snapshot()
    {
        return new EcoPlayerData(name, uuid, wallet.balance(), checking.balance(), savings.balance());
    }

    @Override
    public String name()
    {
        return this.name;
    }

    @Override
    public UUID uuid()
    {
        return this.uuid;
    }

    @Override
    public IAccount wallet()
    {
        return this.wallet;
    }

    @Override
    public IAccount checking()
    {
        return this.checking;
    }

    @Override
    public IAccount savings()
    {
        return this.savings;
    }

    @Override
    public Optional<Player> bukkit()
    {
        return Optional.ofNullable(Bukkit.getPlayer(uuid))
                       .or(() -> Optional.ofNullable(Bukkit.getPlayer(name)));
    }
}
