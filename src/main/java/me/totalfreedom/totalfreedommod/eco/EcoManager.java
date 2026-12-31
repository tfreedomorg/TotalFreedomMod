package me.totalfreedom.totalfreedommod.eco;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.api.economy.AccountKind;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.IEconomy;
import me.totalfreedom.api.economy.ILoan;
import me.totalfreedom.api.economy.ILoan.Interval;
import me.totalfreedom.api.economy.LoanResult;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.api.economy.TransferResult;
import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.sql.PersistenceQueue;
import me.totalfreedom.totalfreedommod.util.FLog;

/**
 * Owns every {@link Bank} and every online player's {@link EcoPlayer}, backed by SQL when the
 * database is available, with JSON snapshots retained only when SQL is unavailable or a write
 * fails.
 */
public class EcoManager extends FreedomService implements IEconomy
{
    /**
     * The id of the server bank. It is also the key its row has always been saved under, so
     * existing databases keep their bank.
     */
    static final String SERVER_BANK_ID = "bank";

    private static final String SERVER_BANK_NAME = "Server Bank";
    private static final long SERVER_BANK_MINT_LIMIT = 5000L;
    private static final Pattern BANK_ID_PATTERN = Pattern.compile("[a-z0-9_]{1,16}");
    private static final int MAXIMUM_BANK_NAME_LENGTH = 64;
    private static final long SHUTDOWN_FLUSH_TIMEOUT_MS = 10L * 1000L;
    private static final long INTEREST_PASS_TICKS = 60L * 60L * 20L;

    private final Map<String, EcoPlayer> ecoPlayers = new HashMap<>(); // key: lowercase username
    private final Map<String, Bank> banks = new ConcurrentHashMap<>(); // key: bank id
    private final Map<UUID, BankLoan> loans = new ConcurrentHashMap<>(); // key: loan id, only loans that still owe something
    private final PersistenceQueue writes = new PersistenceQueue("economy");
    private final Bank serverBank;
    private final EcoJsonStore jsonStore;
    private BukkitTask interestTask;

    private record EcoLoadResult(Optional<EcoPlayerData> data, boolean storageLoaded) {}

    public EcoManager(final FreedomPlugin plugin)
    {
        super(plugin);

        this.serverBank = new Bank(this, SERVER_BANK_ID, SERVER_BANK_NAME, SERVER_BANK_MINT_LIMIT, false);
        this.banks.put(SERVER_BANK_ID, serverBank);
        this.jsonStore = new EcoJsonStore(new File(plugin.getDataFolder(), "economy").toPath());
    }

    @Override
    public void onStart()
    {
        ecoPlayers.clear();

        try
        {
            jsonStore.loadBanks()
                     .forEach(this::applyBankData);
            jsonStore.loadLoans()
                     .forEach(this::applyLoanData);
        }
        catch (IOException ex)
        {
            FLog.error("Could not load the economy JSON fallback", ex);
        }

        for (Player player : server.getOnlinePlayers())
            player(player);

        plugin.database().whenReady(this::reconcileLoadedPlayers); // this will update the players in case sql finishes after this gets initialized.
        plugin.database().whenReady(this::reconcileBanks);
        plugin.database().whenReady(this::reconcileLoans);

        interestTask = server.getScheduler().runTaskTimer(plugin, this::accrueLoadedPlayers, INTEREST_PASS_TICKS, INTEREST_PASS_TICKS);
    }

    @Override
    public void onStop()
    {
        if (interestTask != null)
            interestTask.cancel();

        saveAll();
        writes.await(SHUTDOWN_FLUSH_TIMEOUT_MS);
    }

    @Override
    public IBank serverBank()
    {
        return this.serverBank;
    }

    @Override
    public synchronized IBank createBank(final String id, final String name)
    {
        if (id == null || !BANK_ID_PATTERN.matcher(id.toLowerCase(Locale.ROOT)).matches())
            throw new IllegalArgumentException("A bank id must be 1 to 16 characters from a-z, 0-9 and _.");

        if (name == null || name.isBlank() || name.strip().length() > MAXIMUM_BANK_NAME_LENGTH)
            throw new IllegalArgumentException(String.format("A bank name must be 1 to %d characters.", MAXIMUM_BANK_NAME_LENGTH));

        final String bankId = id.toLowerCase(Locale.ROOT);
        if (banks.containsKey(bankId))
            throw new IllegalArgumentException(String.format("A bank with the id %s already exists.", bankId));

        final Bank created = new Bank(this, bankId, name.strip(), 0L, true);
        banks.put(bankId, created);
        saveBank(created);

        return created;
    }

    @Override
    public Optional<IBank> bank(final String id)
    {
        return Optional.ofNullable(banks.get(id.toLowerCase(Locale.ROOT)));
    }

    @Override
    public Collection<IBank> banks()
    {
        return List.copyOf(banks.values());
    }

    /**
     * @return {@code player}'s {@link IEcoPlayer}, loading it from storage if necessary. May not return null.
     */
    @Override
    public IEcoPlayer player(final Player player)
    {
        final String key = player.getName().toLowerCase(Locale.ROOT);

        final EcoPlayer cached = ecoPlayers.get(key);
        if (cached != null)
            return cached;

        final EcoLoadResult loaded = loadData(player.getName());
        final EcoPlayerData data = loaded.data().orElseGet(() ->
                new EcoPlayerData(player.getName(), player.getUniqueId(), 0, 0, 0, 0, 0, 0, 0));
        final EcoPlayer ecoPlayer = new EcoPlayer(player.getName(),
                player.getUniqueId(),
                serverBank,
                data.walletBalance(),
                data.checkingBalance(),
                data.savingsBalance(),
                data.savingsAccruedAt(),
                data.interestEarned(),
                data.shopSpent(),
                data.donationCredit(),
                loaded.storageLoaded());

        ecoPlayers.put(key, ecoPlayer);
        accrue(ecoPlayer);
        collectDue(ecoPlayer);

        return ecoPlayer;
    }

    @Override
    public Optional<IEcoPlayer> player(final UUID uuid)
    {
        return List.copyOf(ecoPlayers.values())
                   .stream()
                   .filter(ecoPlayer -> ecoPlayer.uuid().equals(uuid))
                   .map(IEcoPlayer.class::cast)
                   .findFirst();
    }

    @Override
    public Collection<IEcoPlayer> players()
    {
        return List.copyOf(ecoPlayers.values());
    }

    @Override
    public Collection<ILoan> loans(final IEcoPlayer borrower)
    {
        return loans.values()
                    .stream()
                    .filter(loan -> loan.borrowerUuid().equals(borrower.uuid()))
                    .filter(loan -> !loan.isSettled())
                    .map(ILoan.class::cast)
                    .toList();
    }

    @Override
    public synchronized TransferResult repay(final ILoan loan, final long amount)
    {
        if (!(loan instanceof BankLoan bankLoan) || loans.get(bankLoan.id()) != bankLoan)
            throw new IllegalArgumentException("That loan is not an unfinished loan this economy holds.");

        final EcoPlayer borrower = (EcoPlayer) player(bankLoan.borrowerUuid())
                .orElseThrow(() -> new IllegalArgumentException("The borrower of that loan is not loaded."));

        final long payment = Math.min(amount, bankLoan.remaining());
        final TransferResult result = move(borrower.checking(), bankLoan.lender().reserve(), payment, 0);
        if (!result.succeeded())
            return result;

        bankLoan.addPaid(payment);
        saveLoan(bankLoan);

        if (bankLoan.isSettled())
            loans.remove(bankLoan.id());

        return result;
    }

    /**
     * Synchronized so the balance reads, checks and writes of a transfer can't interleave with
     * another one (balances are plain volatile longs, so {@code +=} is not atomic on its own).
     * <p>
     * Interest on any savings account involved is paid up to now first, so a new deposit never
     * earns for time it was not there and a withdrawal never loses what it had earned.
     * <p>
     * Anything due on a loan is collected from a checking account before coins leave it, so a
     * borrower cannot empty it just ahead of an installment.
     */
    @Override
    public synchronized TransferResult transfer(final IAccount from, final IAccount to, final long amount, final long tax)
    {
        if (!isPermitted(from, to))
            return new TransferResult(from, to, amount, 0, TStatus.NOT_PERMITTED);

        settleLoans(from);
        settleSavings(from);
        settleSavings(to);

        final long covered = tax <= amount ? donationToward(from, tax) : 0;
        final TransferResult result = move(from, to, amount, tax - covered);
        if (result.succeeded())
            spendDonationCredit(from, covered);

        return result;
    }

    @Override
    public synchronized TransferResult donate(final IEcoPlayer donor, final long amount)
    {
        if (!(donor instanceof EcoPlayer ecoPlayer))
            throw new IllegalArgumentException(String.format("%s is not a player this economy manages.", donor.getClass().getName()));

        final TransferResult result = transfer(ecoPlayer.checking(), serverBank.reserve(), amount, 0);
        if (result.succeeded())
        {
            ecoPlayer.addDonationCredit(amount);
            saveOne(ecoPlayer);
        }

        return result;
    }

    @Override
    public synchronized TransferResult collectTax(final IAccount from, final long amount)
    {
        final IAccount treasury = serverBank.reserve();
        final long covered = isPermitted(from, treasury) ? donationToward(from, amount) : 0;
        if (covered > 0 && covered == amount)
        {
            spendDonationCredit(from, covered);
            return new TransferResult(from, treasury, 0, 0, TStatus.SUCCESS);
        }

        final TransferResult result = transfer(from, treasury, amount - covered, 0);
        if (result.succeeded())
            spendDonationCredit(from, covered);

        return result;
    }

    @Override
    public synchronized void recordShopSpending(final IEcoPlayer player, final long amount)
    {
        if (!(player instanceof EcoPlayer ecoPlayer))
            throw new IllegalArgumentException(String.format("%s is not a player this economy manages.", player.getClass().getName()));

        ecoPlayer.addShopSpent(amount);
        saveOne(ecoPlayer);
    }

    /**
     * Queue a write of the bank's balances and settings.
     */
    void saveBank(final Bank bank)
    {
        writes.enqueue(Mono.defer(() -> saveBankSnapshot(bank, bank.snapshot())));
    }

    /**
     * Pays every online player their savings interest up to now and collects any loan installments
     * that have come due.
     */
    void accrueLoadedPlayers()
    {
        synchronized (this)
        {
            List.copyOf(ecoPlayers.values())
                .forEach(player ->
                {
                    accrue(player);
                    collectDue(player);
                });
        }
    }

    /**
     * Pays {@code principal} out of {@code lender}'s reserve into the borrower's checking account
     * and records the loan. The interest is {@code interestRate} percent of the principal, rounded
     * down, and is added to what is owed. A borrower with an unfinished loan cannot take another.
     * Nothing is recorded unless the payout itself succeeds.
     */
    synchronized LoanResult issueLoan(final Bank lender, final IEcoPlayer borrower, final long principal,
                                      final int interestRate, final Interval interval, final int installments)
    {
        if (interestRate < 0 || interestRate > ILoan.MAXIMUM_INTEREST_RATE)
            throw new IllegalArgumentException(String.format("The interest rate must be between 0 and %d percent.", ILoan.MAXIMUM_INTEREST_RATE));

        if (installments < 1 || installments > ILoan.MAXIMUM_INSTALLMENTS)
            throw new IllegalArgumentException(String.format("A loan must have between 1 and %d installments.", ILoan.MAXIMUM_INSTALLMENTS));

        if (!loans(borrower).isEmpty())
            return new LoanResult(TStatus.ACTIVE_LOAN, Optional.empty());

        final long totalOwed;
        try
        {
            totalOwed = Math.addExact(principal, Math.multiplyExact(principal, interestRate) / 100);
        }
        catch (ArithmeticException overflow)
        {
            return new LoanResult(TStatus.INVALID_AMOUNT, Optional.empty());
        }

        final TransferResult payout = move(lender.reserve(), borrower.checking(), principal, 0);
        if (!payout.succeeded())
            return new LoanResult(payout.status(), Optional.empty());

        final BankLoan loan = new BankLoan(lender, borrower, principal, interestRate, interval, installments, totalOwed);
        loans.put(loan.id(), loan);
        saveLoan(loan);

        return new LoanResult(TStatus.SUCCESS, Optional.of(loan));
    }

    Collection<ILoan> loansOf(final Bank lender)
    {
        return loans.values()
                    .stream()
                    .filter(loan -> loan.lender() == lender)
                    .filter(loan -> !loan.isSettled())
                    .map(ILoan.class::cast)
                    .toList();
    }

    /**
     * Whether coins may move from {@code from} to {@code to}. Everything is open except savings,
     * which only deals with the same owner's checking account.
     */
    private boolean isPermitted(final IAccount from, final IAccount to)
    {
        if (from.kind() != AccountKind.SAVINGS && to.kind() != AccountKind.SAVINGS)
            return true;

        final IAccount savings = from.kind() == AccountKind.SAVINGS ? from : to;
        final IAccount counterpart = savings == from ? to : from;

        return counterpart.kind() == AccountKind.CHECKING && counterpart.owner().equals(savings.owner());
    }

    /**
     * @return How many coins of {@code tax} the donations of {@code account}'s owner can pay, at most all of it.
     */
    private long donationToward(final IAccount account, final long tax)
    {
        if (tax <= 0)
            return 0;

        return accountOf(account).player()
                                 .map(player -> Math.min(player.donationCredit(), tax))
                                 .orElse(0L);
    }

    private void spendDonationCredit(final IAccount account, final long amount)
    {
        if (amount <= 0)
            return;

        accountOf(account).player()
                          .ifPresent(player ->
                          {
                              player.addDonationCredit(-amount);
                              saveOne(player);
                          });
    }

    private void settleLoans(final IAccount account)
    {
        if (account.kind() != AccountKind.CHECKING)
            return;

        accountOf(account).player()
                          .ifPresent(this::collectDue);
    }

    /**
     * Takes what has come due on each of {@code player}'s loans out of their checking account, the
     * oldest loan first. A loan is only ever paid what checking holds, so a short account leaves
     * the rest due until a later pass, with no penalty added. Nothing is collected before the
     * player's saved data has loaded, because the balance is not trustworthy until then.
     */
    private synchronized void collectDue(final EcoPlayer player)
    {
        if (!player.storageLoaded())
            return;

        final Account checking = (Account) player.checking();

        loans.values()
             .stream()
             .filter(loan -> loan.borrowerUuid().equals(player.uuid()))
             .sorted(Comparator.comparingLong(BankLoan::issuedAt))
             .forEach(loan -> collectInstallment(player, checking, loan));
    }

    /**
     * Collects what checking can cover of what is due on {@code loan}, then charges the late fee
     * for any installment that is still uncovered. Collecting first means a borrower who has the
     * money is never fined for it. Fees are due straight away and are taken on the next pass.
     */
    private void collectInstallment(final EcoPlayer player, final Account checking, final BankLoan loan)
    {
        final long payment = Math.min(loan.amountDue(), checking.balance());
        final boolean collected = payment > 0 && move(checking, loan.lender().reserve(), payment, 0).succeeded();
        if (collected)
            loan.addPaid(payment);

        final long feeAdded = loan.assessOverdueFees();
        if (!collected && feeAdded == 0)
            return;

        saveLoan(loan);

        if (loan.isSettled())
            loans.remove(loan.id());

        player.bukkit()
              .ifPresent(online -> notifyPayment(online, loan, collected ? payment : 0, feeAdded));
    }

    private void notifyPayment(final Player online, final BankLoan loan, final long payment, final long feeAdded)
    {
        final TagResolver details = TagResolver.resolver(
                Placeholder.unparsed("bank", loan.lender().name()),
                Formatter.number("amount", payment),
                Formatter.number("fee", feeAdded),
                Formatter.number("remaining", loan.remaining()),
                Formatter.number("overdue", loan.amountDue()));

        if (payment > 0 && loan.isSettled())
            plugin.messages().send(online, "<green>Your loan from <bank> is paid off. The last payment was <amount> coins.", details);
        else if (payment > 0)
            plugin.messages().send(online, "<yellow>Collected <amount> coins from your checking account for your loan from <bank>. <remaining> coins left to pay.", details);

        if (feeAdded > 0)
            plugin.messages().send(online, "<red>You missed a payment on your loan from <bank>. A late fee of <fee> coins was added.", details);

        if (loan.isOverdue())
            plugin.messages().send(online, "<red>Your checking account ran short. <overdue> coins are still overdue, so keep it funded with /bank deposit.", details);
    }

    /**
     * Pays a savings account's interest up to now and restarts its clock, ahead of a change to its
     * balance. Restarting the clock is what stops a later, bigger balance from being paid for time
     * it was not there. The price is that interest under a whole coin which had not built up to one
     * yet is dropped at that moment, which is less than a coin per change.
     */
    private void settleSavings(final IAccount account)
    {
        if (account.kind() != AccountKind.SAVINGS)
            return;

        accountOf(account).player()
                          .ifPresent(player ->
                          {
                              accrue(player);

                              if (player.storageLoaded())
                                  player.setSavingsAccruedAt(Instant.now().getEpochSecond());
                          });
    }

    /**
     * Pays {@code player} the interest their savings earned since they were last paid, out of the
     * reserve of the bank that holds them. Callers hold this manager's lock.
     * <p>
     * Time only counts while there is something earning. With no savings or no stamp
     * yet, the clock just starts now. A rate of 0 simply earns nothing. Interest worth less than a whole coin is left to build up
     * and the clock is not moved, so small balances still earn once enough time has passed, until the
     * balance changes (see {@link #settleSavings}). When
     * the reserve cannot cover what is owed it pays what it has, and the rest is not owed later.
     * Nothing is paid before the player's saved data has loaded, because the real stamp is not
     * known until then.
     */
    private void accrue(final EcoPlayer player)
    {
        if (!player.storageLoaded())
            return;

        final long now = Instant.now().getEpochSecond();
        final Account savings = (Account) player.savings();
        final Bank holder = (Bank) savings.bank().orElse(serverBank);

        if (player.savingsAccruedAt() == 0 || savings.balance() == 0)
        {
            player.setSavingsAccruedAt(now);
            return;
        }

        final long earned = holder.interestFor(savings.balance(), player.savingsAccruedAt(), now);
        if (earned < 1)
            return;

        player.setSavingsAccruedAt(now);

        final long payable = Math.min(earned, holder.reserve().balance());
        if (payable > 0 && move(holder.reserve(), savings, payable, 0).succeeded())
        {
            player.addInterestEarned(payable);
            saveOne(player);
        }
    }

    /**
     * The transfer itself, with no interest settling, so interest payouts can use it without
     * recursing back through {@link #transfer}. Callers hold this manager's lock.
     */
    private TransferResult move(final IAccount from, final IAccount to, final long amount, final long tax)
    {
        if (amount <= 0 || tax < 0 || tax > amount)
            return new TransferResult(from, to, amount, 0, TStatus.INVALID_AMOUNT);

        final Account source = accountOf(from);
        final Account target = accountOf(to);
        final Account treasury = (Account) serverBank.reserve();

        final long sourceBefore = source.balance();
        if (sourceBefore < amount)
            return new TransferResult(from, to, amount, 0, TStatus.INSUFFICIENT_FUNDS);

        source.setBalance(sourceBefore - amount);

        final long targetBefore = target.balance();
        if (targetBefore > Long.MAX_VALUE - (amount - tax))
        {
            source.setBalance(sourceBefore);
            return new TransferResult(from, to, amount, 0, TStatus.BALANCE_LIMIT);
        }
        target.setBalance(targetBefore + (amount - tax));

        final long treasuryBefore = treasury.balance();
        if (treasuryBefore > Long.MAX_VALUE - tax)
        {
            target.setBalance(targetBefore);
            source.setBalance(sourceBefore);
            return new TransferResult(from, to, amount, 0, TStatus.BALANCE_LIMIT);
        }
        treasury.setBalance(treasuryBefore + tax);

        Stream.of(source, target)
              .map(Account::player)
              .flatMap(Optional::stream)
              .distinct()
              .forEach(this::saveOne);
        Stream.concat(Stream.of(source, target), Stream.of(treasury))
              .map(Account::owner)
              .filter(Bank.class::isInstance)
              .map(Bank.class::cast)
              .distinct()
              .forEach(this::saveBank);

        return new TransferResult(from, to, amount, tax, TStatus.SUCCESS);
    }

    /**
     * Every account this plugin hands out is an {@link Account}; anything else cannot be written to.
     */
    private Account accountOf(final IAccount account)
    {
        if (account instanceof Account ours)
            return ours;

        throw new IllegalArgumentException(String.format("%s cannot take part in a transfer.", account.getClass().getName()));
    }

    private void saveAll()
    {
        List.copyOf(ecoPlayers.values())
            .forEach(this::saveOne);
        banks.values()
             .forEach(this::saveBank);
    }

    private void saveOne(final EcoPlayer player)
    {
        writes.enqueue(Mono.defer(() -> savePlayerSnapshot(player, player.snapshot())));
    }

    private Mono<Void> savePlayerSnapshot(final EcoPlayer player, final EcoPlayerData snapshot)
    {
        if (!player.storageLoaded() && !sqlUnavailable())
            return Mono.empty();

        final boolean balanceChanged = player.hasBalanceChanges(snapshot);
        final boolean hasFallback = jsonStore.hasPlayer(snapshot.username());

        if (!balanceChanged && !hasFallback)
            return Mono.empty();

        if (!usingSql())
            return balanceChanged ? savePlayerFallback(player, snapshot) : Mono.empty();

        return plugin.database().getEconomyRepository()
                .save(snapshot)
                .thenReturn(true)
                .doOnNext(ignored -> player.markPersisted(snapshot))
                .doOnError(ex -> FLog.error("Could not save economy data for {} to SQL", snapshot.username(), ex))
                .onErrorResume(ex -> balanceChanged
                        ? savePlayerFallback(player, snapshot).thenReturn(false)
                        : Mono.just(false))
                .flatMap(savedToSql -> savedToSql && jsonStore.hasPlayer(snapshot.username())
                        ? deletePlayerFallback(snapshot.username())
                        : Mono.empty());
    }

    private Mono<Void> savePlayerFallback(final EcoPlayer player, final EcoPlayerData snapshot)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.savePlayer(snapshot);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnSuccess(ignored -> player.markPersisted(snapshot))
                .doOnError(ex -> FLog.error("Could not save economy data for {} to the JSON fallback", snapshot.username(), ex))
                .then();
    }

    private Mono<Void> deletePlayerFallback(final String username)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.deletePlayer(username);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(ex -> FLog.error("Could not remove the synced economy JSON fallback for {}", username, ex))
                .then();
    }

    private EcoLoadResult loadData(final String username)
    {
        try
        {
            final Optional<EcoPlayerData> jsonData = jsonStore.loadPlayer(username);
            if (jsonData.isPresent())
                return new EcoLoadResult(jsonData, true);
        }
        catch (IOException ex)
        {
            FLog.error("Failed to load economy data for {} from the JSON fallback", username, ex);
        }

        if (usingSql())
        {
            try
            {
                final Optional<EcoPlayerData> sqlData = plugin.database().getEconomyRepository().findByUsername(username);
                return new EcoLoadResult(sqlData, true);
            }
            catch (Exception ex)
            {
                FLog.warn("Failed to load economy data for {} from SQL", username, ex);
            }
        }

        return new EcoLoadResult(Optional.empty(), false);
    }

    private void reconcileLoadedPlayers()
    {
        if (!usingSql())
            return;

        List.copyOf(ecoPlayers.values())
            .forEach(ecoPlayer ->
            {
                final EcoLoadResult loaded = loadData(ecoPlayer.name());
                if (!loaded.storageLoaded())
                    return;

                final EcoPlayerData snapshot = loaded.data().orElseGet(() ->
                        new EcoPlayerData(ecoPlayer.name(), ecoPlayer.uuid(), 0, 0, 0, 0, 0, 0, 0));
                ecoPlayer.reconcileSnapshot(snapshot);
                accrue(ecoPlayer);
                collectDue(ecoPlayer);

                if (jsonStore.hasPlayer(ecoPlayer.name()) || ecoPlayer.hasBalanceChanges(
                        new EcoPlayerData(ecoPlayer.name(), ecoPlayer.uuid(), snapshot.walletBalance(),
                                snapshot.checkingBalance(), snapshot.savingsBalance(), snapshot.savingsAccruedAt(),
                                snapshot.interestEarned(), snapshot.shopSpent(), snapshot.donationCredit())))
                    saveOne(ecoPlayer);
            });
    }

    private Mono<Void> saveBankSnapshot(final Bank bank, final EcoBankData snapshot)
    {
        if (!bank.loaded() && !sqlUnavailable())
            return Mono.empty();

        final boolean changed = !snapshot.equals(bank.persisted());
        final boolean hasFallback = jsonStore.hasBank(snapshot.id());

        if (!changed && !hasFallback)
            return Mono.empty();

        if (!usingSql())
            return changed ? saveBankFallback(bank, snapshot) : Mono.empty();

        return plugin.database().getEconomyRepository()
                .saveBankAsync(snapshot)
                .thenReturn(true)
                .doOnNext(ignored -> bank.markPersisted(snapshot))
                .doOnError(ex -> FLog.error("Could not save bank {} to SQL", snapshot.id(), ex))
                .onErrorResume(ex -> changed
                        ? saveBankFallback(bank, snapshot).thenReturn(false)
                        : Mono.just(false))
                .flatMap(savedToSql -> savedToSql && jsonStore.hasBank(snapshot.id())
                        ? deleteBankFallback(snapshot.id())
                        : Mono.empty());
    }

    private Mono<Void> saveBankFallback(final Bank bank, final EcoBankData snapshot)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.saveBank(snapshot);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnSuccess(ignored -> bank.markPersisted(snapshot))
                .doOnError(ex -> FLog.error("Could not save bank {} to the JSON fallback", snapshot.id(), ex))
                .then();
    }

    private Mono<Void> deleteBankFallback(final String id)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.deleteBank(id);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(ex -> FLog.error("Could not remove the synced bank JSON fallback for {}", id, ex))
                .then();
    }

    /**
     * Brings the live bank with this data's id up to date with storage, creating the bank first
     * if storage knows of one that has not been loaded yet (such as a kingdom's, after a restart).
     */
    private void applyBankData(final EcoBankData data)
    {
        banks.computeIfAbsent(data.id(), id -> new Bank(this, id, data.name(), 0L, false))
             .reconcile(data);
    }

    /**
     * Loads every stored bank, applying it over the live one. A JSON fallback beats SQL for the
     * same bank, because it holds changes SQL never received. Banks that storage has never seen,
     * such as a first-ever server bank, are marked loaded as they are, then everything is saved.
     */
    private void reconcileBanks()
    {
        if (!usingSql())
            return;

        try
        {
            final Map<String, EcoBankData> stored = new HashMap<>();
            plugin.database().getEconomyRepository().loadAllBanks()
                  .forEach(data -> stored.put(data.id(), data));
            jsonStore.loadBanks()
                     .forEach(data -> stored.put(data.id(), data));

            stored.values()
                  .forEach(this::applyBankData);
            banks.values()
                 .stream()
                 .filter(bank -> !bank.loaded())
                 .forEach(bank -> bank.reconcile(new EcoBankData(bank.id(), bank.name(), 0L, 0, 0L, 0L, 0, 0L)));
            banks.values()
                 .forEach(this::saveBank);
        }
        catch (Exception ex)
        {
            FLog.warn("Failed to load bank data from SQL", ex);
        }
    }

    private void saveLoan(final BankLoan loan)
    {
        writes.enqueue(Mono.defer(() -> saveLoanSnapshot(loan.snapshot())));
    }

    private Mono<Void> saveLoanSnapshot(final LoanData snapshot)
    {
        if (!usingSql())
            return saveLoanFallback(snapshot);

        return plugin.database().getEconomyRepository()
                .saveLoanAsync(snapshot)
                .thenReturn(true)
                .doOnError(ex -> FLog.error("Could not save loan {} to SQL", snapshot.id(), ex))
                .onErrorResume(ex -> saveLoanFallback(snapshot).thenReturn(false))
                .flatMap(savedToSql -> savedToSql && jsonStore.hasLoan(snapshot.id())
                        ? deleteLoanFallback(snapshot.id())
                        : Mono.empty());
    }

    private Mono<Void> saveLoanFallback(final LoanData snapshot)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.saveLoan(snapshot);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(ex -> FLog.error("Could not save loan {} to the JSON fallback", snapshot.id(), ex))
                .then();
    }

    private Mono<Void> deleteLoanFallback(final String id)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.deleteLoan(id);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(ex -> FLog.error("Could not remove the synced loan JSON fallback for {}", id, ex))
                .then();
    }

    /**
     * Brings the live loan with this data's id up to date with storage, creating it first if it has
     * not been loaded yet. Only the amount paid can differ between copies, and payments are never
     * undone, so the larger figure wins. A loan that ends up fully repaid is saved one last time,
     * so a stale copy in another store cannot bring it back, and then dropped from memory. A loan
     * whose bank is not known yet is skipped; storage still has it for the next start.
     */
    private void applyLoanData(final LoanData data)
    {
        final Bank lender = banks.get(data.bankId());
        if (lender == null)
        {
            FLog.warn("Skipping loan {} because bank {} is not loaded", data.id(), data.bankId());
            return;
        }

        final UUID id = UUID.fromString(data.id());
        final BankLoan loan = loans.computeIfAbsent(id, ignored -> new BankLoan(data, lender));
        loan.reconcileFrom(data);

        if (!loan.isSettled())
            return;

        saveLoan(loan);
        loans.remove(id);
    }

    /**
     * Loads every unfinished loan from SQL and the JSON fallback, then saves them all so anything
     * only the fallback held reaches SQL. Online borrowers are charged what has come due.
     */
    private void reconcileLoans()
    {
        if (!usingSql())
            return;

        try
        {
            plugin.database().getEconomyRepository().loadActiveLoans()
                  .forEach(this::applyLoanData);
            jsonStore.loadLoans()
                     .forEach(this::applyLoanData);
            loans.values()
                 .forEach(this::saveLoan);
            List.copyOf(ecoPlayers.values())
                .forEach(this::collectDue);
        }
        catch (Exception ex)
        {
            FLog.warn("Failed to load loan data from SQL", ex);
        }
    }

    /**
     * Whether SQL is never going to be there, because it is not set up or failed to start. Writes
     * are held back until storage has been read so a fresh, empty balance cannot overwrite real
     * data once SQL connects; with no SQL coming that wait would last forever, so saving to the
     * JSON fallback goes ahead instead.
     */
    private boolean sqlUnavailable()
    {
        return plugin.database() == null || plugin.database().hasFailed();
    }

    private boolean usingSql()
    {
        return plugin.database() != null && plugin.database().isInitialized();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(final PlayerJoinEvent event)
    {
        player(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerQuit(final PlayerQuitEvent event)
    {
        final EcoPlayer ecoPlayer = ecoPlayers.remove(event.getPlayer().getName().toLowerCase(Locale.ROOT));

        if (ecoPlayer != null)
        {
            saveOne(ecoPlayer);
            if (!plugin.isEnabled())
                writes.await(SHUTDOWN_FLUSH_TIMEOUT_MS);
        }
    }
}
