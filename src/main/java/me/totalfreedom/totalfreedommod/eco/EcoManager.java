package me.totalfreedom.totalfreedommod.eco;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.IEconomy;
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

    private final Map<String, EcoPlayer> ecoPlayers = new HashMap<>(); // key: lowercase username
    private final Map<String, Bank> banks = new ConcurrentHashMap<>(); // key: bank id
    private final PersistenceQueue writes = new PersistenceQueue("economy");
    private final Bank serverBank;
    private final EcoJsonStore jsonStore;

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
        }
        catch (IOException ex)
        {
            FLog.error("Could not load the economy JSON fallback", ex);
        }

        for (Player player : server.getOnlinePlayers())
            player(player);

        plugin.database().whenReady(this::reconcileLoadedPlayers); // this will update the players in case sql finishes after this gets initialized.
        plugin.database().whenReady(this::reconcileBanks);
    }

    @Override
    public void onStop()
    {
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
                new EcoPlayerData(player.getName(), player.getUniqueId(), 0, 0, 0));
        final EcoPlayer ecoPlayer = new EcoPlayer(player.getName(),
                player.getUniqueId(),
                serverBank,
                data.walletBalance(),
                data.checkingBalance(),
                data.savingsBalance(),
                loaded.storageLoaded());

        ecoPlayers.put(key, ecoPlayer);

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

    /**
     * Synchronized so the balance reads, checks and writes below can't interleave with another
     * transfer (balances are plain volatile longs, so {@code +=} is not atomic on its own).
     */
    @Override
    public synchronized TransferResult transfer(final IAccount from, final IAccount to, final long amount, final long tax)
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
     * Queue a write of the bank's balances and settings.
     */
    void saveBank(final Bank bank)
    {
        writes.enqueue(Mono.defer(() -> saveBankSnapshot(bank, bank.snapshot())));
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
        if (!player.storageLoaded())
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
                        new EcoPlayerData(ecoPlayer.name(), ecoPlayer.uuid(), 0, 0, 0));
                ecoPlayer.reconcileSnapshot(snapshot);

                if (jsonStore.hasPlayer(ecoPlayer.name()) || ecoPlayer.hasBalanceChanges(
                        new EcoPlayerData(ecoPlayer.name(), ecoPlayer.uuid(), snapshot.walletBalance(),
                                snapshot.checkingBalance(), snapshot.savingsBalance())))
                    saveOne(ecoPlayer);
            });
    }

    private Mono<Void> saveBankSnapshot(final Bank bank, final EcoBankData snapshot)
    {
        if (!bank.loaded())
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
                 .forEach(bank -> bank.reconcile(new EcoBankData(bank.id(), bank.name(), 0L, 0, 0L, 0L)));
            banks.values()
                 .forEach(this::saveBank);
        }
        catch (Exception ex)
        {
            FLog.warn("Failed to load bank data from SQL", ex);
        }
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
