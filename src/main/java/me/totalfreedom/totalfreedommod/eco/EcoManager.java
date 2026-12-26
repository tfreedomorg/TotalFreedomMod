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

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoManager;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.sql.PersistenceQueue;
import me.totalfreedom.totalfreedommod.util.FLog;

/**
 * Owns the {@link Bank} and every online player's {@link EcoPlayer}, backed by SQL when the
 * database is available, with JSON snapshots retained only when SQL is unavailable or a write
 * fails.
 */
public class EcoManager extends FreedomService implements IEcoManager
{

    private static final long SHUTDOWN_FLUSH_TIMEOUT_MS = 10L * 1000L;

    private final Map<String, EcoPlayer> ecoPlayers = new HashMap<>(); // key: lowercase username
    private final PersistenceQueue writes = new PersistenceQueue("economy");
    private final Bank bank;
    private final EcoJsonStore jsonStore;
    private volatile EcoBankData persistedBank = new EcoBankData(0, 0);
    private volatile boolean bankLoaded;

    private record EcoLoadResult(Optional<EcoPlayerData> data, boolean storageLoaded) {}

    public EcoManager(final FreedomPlugin plugin)
    {
        super(plugin);

        this.bank = new Bank(this);
        this.jsonStore = new EcoJsonStore(new File(plugin.getDataFolder(), "economy").toPath());
    }

    @Override
    public void onStart()
    {
        ecoPlayers.clear();

        try
        {
            jsonStore.loadBank().ifPresent(data ->
            {
                bank.applySnapshot(data);
                persistedBank = data;
            });
        }
        catch (IOException ex)
        {
            FLog.error("Could not load the economy JSON fallback", ex);
        }

        for (Player player : server.getOnlinePlayers())
            getEcoPlayer(player); // this will load all players into memory and put them in the map. 

        plugin.database().whenReady(this::reconcileLoadedPlayers); // this will update the players in case sql finishes after this gets initialized.
        plugin.database().whenReady(this::reconcileBank); // this will update the bank info for the same reason
    }

    @Override
    public void onStop()
    {
        save();
        writes.await(SHUTDOWN_FLUSH_TIMEOUT_MS);
    }

    public IBank bank()
    {
        return this.bank;
    }

    /**
     * @return {@code player}'s {@link IEcoPlayer}, loading it from storage if necessary. May not return null.
     */
    public IEcoPlayer getEcoPlayer(final Player player)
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
                data.walletBalance(),
                data.checkingBalance(),
                data.savingsBalance(),
                loaded.storageLoaded());

        ecoPlayers.put(key, ecoPlayer);

        return ecoPlayer;
    }

    public Optional<IEcoPlayer> getLoadedEcoPlayer(final String username)
    {
        return Optional.ofNullable(ecoPlayers.get(username.toLowerCase(Locale.ROOT)));
    }

    /**
     * @return Every currently loaded (online) player's economy data.
     */
    public Collection<IEcoPlayer> getLoadedPlayers()
    {
        return List.copyOf(ecoPlayers.values());
    }

    /**
     * Queue a write of every loaded player's balances, plus the bank's own.
     */
    public void save()
    {
        List.copyOf(ecoPlayers.values())
            .forEach(this::saveOne);
        saveBank();
    }

    @Override
    public void save(final IEcoPlayer player)
    {
        if (!(player instanceof EcoPlayer ecoPlayer))
            throw new IllegalArgumentException("Cannot save economy data from an unmanaged player account.");

        saveOne(ecoPlayer);
        saveBank();
    }

    private void saveOne(final EcoPlayer player)
    {
        writes.enqueue(Mono.defer(() -> savePlayerSnapshot(player, new EcoPlayerData(player.name(),
                player.uuid(),
                player.getWallet().balance(),
                player.getBankAccount().checkingBalance(),
                player.getBankAccount().savingsBalance()))));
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

    private void saveBank()
    {
        writes.enqueue(Mono.defer(() -> saveBankSnapshot(new EcoBankData(
                bank.bankNative().checkingBalance(), bank.bankNative().savingsBalance()))));
    }

    private Mono<Void> saveBankSnapshot(final EcoBankData snapshot)
    {
        if (!bankLoaded)
            return Mono.empty();

        final boolean balanceChanged = !snapshot.equals(persistedBank);
        final boolean hasFallback = jsonStore.hasBank();

        if (!balanceChanged && !hasFallback)
            return Mono.empty();

        if (!usingSql())
            return balanceChanged ? saveBankFallback(snapshot) : Mono.empty();

        return plugin.database().getEconomyRepository()
                .saveBankAsync(snapshot)
                .thenReturn(true)
                .doOnNext(ignored -> persistedBank = snapshot)
                .doOnError(ex -> FLog.error("Could not save bank data to SQL", ex))
                .onErrorResume(ex -> balanceChanged
                        ? saveBankFallback(snapshot).thenReturn(false)
                        : Mono.just(false))
                .flatMap(savedToSql -> savedToSql && jsonStore.hasBank()
                        ? deleteBankFallback()
                        : Mono.empty());
    }

    private Mono<Void> saveBankFallback(final EcoBankData snapshot)
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.saveBank(snapshot);
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnSuccess(ignored -> persistedBank = snapshot)
                .doOnError(ex -> FLog.error("Could not save economy bank data to the JSON fallback", ex))
                .then();
    }

    private Mono<Void> deleteBankFallback()
    {
        return Mono.fromCallable(() ->
                {
                    jsonStore.deleteBank();
                    return true;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnError(ex -> FLog.error("Could not remove the synced economy bank JSON fallback", ex))
                .then();
    }

    /**
     * Loads the bank's persisted balances, applying them if found or persisting the bank's
     * current (default) balances if this is the first time it has ever started.
     */
    private void reconcileBank()
    {
        if (!usingSql())
            return;

        try
        {
            final Optional<EcoBankData> jsonData = jsonStore.loadBank();

            if (jsonData.isPresent())
                bank.applySnapshot(jsonData.get());
            else
            {
                final EcoBankData data = plugin.database().getEconomyRepository().loadBank()
                        .orElse(new EcoBankData(0, 0));
                bank.applySnapshot(data);
            }
            saveBank();
        }
        catch (Exception ex)
        {
            FLog.warn("Failed to load bank data from SQL", ex);
        }
    }

    void reconcileBankSnapshot(final EcoBankData data)
    {
        bank.reconcileSnapshot(data, persistedBank);
        persistedBank = data;
        bankLoaded = true;
    }

    private boolean usingSql()
    {
        return plugin.database() != null && plugin.database().isInitialized();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(final PlayerJoinEvent event)
    {
        getEcoPlayer(event.getPlayer());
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
