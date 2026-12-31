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
    private volatile long savingsAccruedAt;
    private volatile long interestEarned;
    private volatile long shopSpent;
    private volatile long donationCredit;
    private volatile EcoPlayerData persistedSnapshot;
    private volatile boolean storageLoaded;

    /**
     * @param bank the bank this player's checking and savings are held at
     */
    EcoPlayer(final String name, final UUID uuid, final IBank bank, final long walletBalance, final long checkingBalance,
              final long savingsBalance, final long savingsAccruedAt, final long interestEarned, final long shopSpent,
              final long donationCredit, final boolean storageLoaded)
    {
        this.name = name;
        this.uuid = uuid;
        this.wallet = new Account(this, AccountKind.WALLET, null, walletBalance);
        this.checking = new Account(this, AccountKind.CHECKING, bank, checkingBalance);
        this.savings = new Account(this, AccountKind.SAVINGS, bank, savingsBalance);
        this.savingsAccruedAt = savingsAccruedAt;
        this.interestEarned = interestEarned;
        this.shopSpent = shopSpent;
        this.donationCredit = donationCredit;
        this.persistedSnapshot = new EcoPlayerData(name, uuid, walletBalance, checkingBalance, savingsBalance, savingsAccruedAt,
                interestEarned, shopSpent, donationCredit);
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
        savingsAccruedAt = Math.max(savingsAccruedAt, data.savingsAccruedAt());
        interestEarned = data.interestEarned() + (interestEarned - previous.interestEarned());
        shopSpent = data.shopSpent() + (shopSpent - previous.shopSpent());
        donationCredit = data.donationCredit() + (donationCredit - previous.donationCredit());
        persistedSnapshot = data;
        storageLoaded = true;
    }

    boolean storageLoaded()
    {
        return storageLoaded;
    }

    /**
     * Whether any balance differs from what is saved. The accrual stamp is left out on purpose: it
     * moves for every saver on every interest pass, and it is saved along with the next balance
     * change anyway, so counting it would rewrite every player's row each time.
     */
    boolean hasBalanceChanges(final EcoPlayerData snapshot)
    {
        final EcoPlayerData persisted = persistedSnapshot;
        return snapshot.walletBalance() != persisted.walletBalance()
                || snapshot.checkingBalance() != persisted.checkingBalance()
                || snapshot.savingsBalance() != persisted.savingsBalance()
                || snapshot.interestEarned() != persisted.interestEarned()
                || snapshot.shopSpent() != persisted.shopSpent()
                || snapshot.donationCredit() != persisted.donationCredit();
    }

    void markPersisted(final EcoPlayerData snapshot)
    {
        persistedSnapshot = snapshot;
        storageLoaded = true;
    }

    long savingsAccruedAt()
    {
        return savingsAccruedAt;
    }

    void addInterestEarned(final long amount)
    {
        interestEarned += amount;
    }

    void addShopSpent(final long amount)
    {
        shopSpent = Math.max(0, shopSpent + amount);
    }

    long donationCredit()
    {
        return donationCredit;
    }

    void addDonationCredit(final long amount)
    {
        donationCredit += amount;
    }

    void setSavingsAccruedAt(final long savingsAccruedAt)
    {
        this.savingsAccruedAt = savingsAccruedAt;
        this.interestEarned = interestEarned;
        this.shopSpent = shopSpent;
    }

    EcoPlayerData snapshot()
    {
        return new EcoPlayerData(name, uuid, wallet.balance(), checking.balance(), savings.balance(), savingsAccruedAt,
                interestEarned, shopSpent, donationCredit);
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
    public long interestEarned()
    {
        return this.interestEarned;
    }

    @Override
    public long shopSpent()
    {
        return this.shopSpent;
    }

    @Override
    public Optional<Player> bukkit()
    {
        return Optional.ofNullable(Bukkit.getPlayer(uuid))
                       .or(() -> Optional.ofNullable(Bukkit.getPlayer(name)));
    }
}
