package me.totalfreedom.totalfreedommod.sql;

import java.io.File;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.api.sql.DatabaseType;
import me.totalfreedom.api.sql.IFreedomDatabase;
import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.banning.PunishmentPoints;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.sql.adapter.*;
import me.totalfreedom.totalfreedommod.util.FLog;
import me.totalfreedom.totalfreedommod.util.FTask;

/**
 * Central database management service.
 * Handles database initialization, adapter creation, and provides access to repositories.
 * 
 * This is the main entry point for database operations in TotalFreedomMod.
 * It initializes the appropriate database adapter based on configuration and
 * provides repository access for Admin, Ban, and Permban data.
 */
public class FreedomDatabase extends FreedomService implements IFreedomDatabase
{
    private ConnectionHandler connectionHandler;
    private StatementHandler statementHandler;
    private DatabaseAdapter adapter;
    private volatile boolean initialized = false;
    private volatile boolean punishmentHistorySqlReady = false;

    /**
     * Callbacks waiting on the database, and whether they have already been drained. Both are
     * touched only on the main thread, so registering during {@code onStart} cannot race the
     * drain that happens once the background bootstrap finishes.
     */
    private final List<Runnable> readyCallbacks = new ArrayList<>();
    private boolean readyFired = false;

    /**
     * Set when the pool or the schema could not be built, which is final until the next start. Domains
     * use it to tell a database that is still connecting from one that is never coming, so they know
     * whether holding writes back for it is still worth it.
     */
    private volatile boolean initializationFailed = false;

    /**
     * Held while one punishment is recorded and its points checked, see
     * {@link #recordPunishmentAsync(PunishmentHistoryEntry)}.
     */
    private final Object punishmentLock = new Object();
    private PunishJsonFallback fallbackPunishmentHistoryRepository;

    public FreedomDatabase(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        initializeAsync();
    }

    @Override
    public void onStop()
    {
        shutdown();
    }

    /**
     * Build the connection pool, run schema migrations, then fold any legacy YAML data in,
     * entirely on a background thread. {@code onEnable} does not wait for any of it: every
     * domain starts on its JSON snapshot and swaps to SQL through {@link #whenReady(Runnable)}
     * once this finishes, so an unreachable database host delays nothing but the swap.
     */
    public void initializeAsync()
    {
        if (initialized)
        {
            FLog.warn("DatabaseManager already initialized");
            return;
        }

        FLog.info("Initializing database in the background...");

        connectionHandler = new ConnectionHandler(plugin);
        final SQLProperties properties = connectionHandler.getSqlProperties();
        final DatabaseType dbType = properties.getDatabaseType();

        Mono.fromCallable(() ->
        {
            connectionHandler.connect();
            statementHandler = new StatementHandler(connectionHandler);
            DatabaseAdapter created = AdapterFactory.createAdapter(plugin, properties, connectionHandler, statementHandler);
            created.initialize();
            return created;
        })
            .subscribeOn(Schedulers.boundedElastic())
            .doOnNext(built ->
            {
                adapter = built;
                initialized = true;
                FLog.info("Database initialized successfully ({})", dbType.getName());
            })
            // Migrations have to finish before any domain reads SQL, so they ride this
            // chain rather than registering as another ready callback.
            .then(Mono.defer(() -> new YamlMigrationService(plugin, this).runMigrations()))
            .then(Mono.fromCallable(() ->
            {
                synchronized (punishmentLock)
                {
                    migratePunishmentHistory();
                    punishmentHistorySqlReady = true;
                }
                return true;
            }))
            .subscribe(
                    ignored -> {},
                    ex ->
                    {
                        initializationFailed = true;
                        FLog.error("Failed to initialize database, every domain stays on its JSON fallback", ex);
                    },
                    () -> sync("FreedomDatabase/ready", this::fireReady));
    }

    /**
     * Register {@code callback} to run on the main thread once the database is up and its YAML
     * migrations have finished, or immediately if that has already happened. Callbacks run in
     * registration order and are skipped entirely if the database never comes up.
     * <p>
     * Main thread only.
     */
    public void whenReady(final Runnable callback)
    {
        if (readyFired)
        {
            callback.run();
            return;
        }
        readyCallbacks.add(callback);
    }

    /**
     * Run {@code query} off the main thread and hand its result to {@code apply} back on it.
     * A failed or empty query logs against {@code label} and runs {@code onFailure} instead,
     * also on the main thread.
     */
    public <T> void readAsync(final String label, final Mono<T> query, final Consumer<T> apply,
            final Runnable onFailure)
    {
        query.switchIfEmpty(Mono.error(new IllegalStateException("query returned no result")))
                .subscribe(
                        result -> sync(label, () -> apply.accept(result)),
                        ex ->
                        {
                            FLog.warn("{} failed", label, ex);
                            sync(label, onFailure);
                        });
    }

    /**
     * Run {@code body} on the main thread, or inline if the plugin is already disabled.
     */
    public void sync(final String label, final Runnable body)
    {
        if (!plugin.isEnabled())
        {
            FTask.run(label, body);
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, FTask.guard(label, body));
    }

    /**
     * {@link #sync} as a {@link Mono} that completes only once {@code body} has run on the main
     * thread, whether or not it threw. Chain on this rather than on a bare {@code sync} call when
     * a persistence queue must hold its place until memory has been updated; {@code sync} itself
     * returns as soon as the task is scheduled.
     */
    public Mono<Void> syncMono(final String label, final Runnable body)
    {
        return Mono.create(sink -> sync(label, () ->
        {
            try
            {
                body.run();
            }
            finally
            {
                sink.success();
            }
        }));
    }

    /**
     * Shutdown the database connection.
     */
    public void shutdown()
    {
        if (!initialized)
        {
            return;
        }

        FLog.info("Shutting down database...");

        if (adapter != null)
        {
            adapter.shutdown();
        }

        if (statementHandler != null)
        {
            statementHandler.close();
        }

        initialized = false;
        initializationFailed = false;
        punishmentHistorySqlReady = false;
        fallbackPunishmentHistoryRepository = null;

        // Cleared so a tfm reload queues the domains' swap callbacks again instead of running them immediately against a pool that is still being rebuilt. 
        readyFired = false;
        readyCallbacks.clear();

        FLog.info("Database shutdown complete");
    }

    /**
     * Whether starting the database failed for good, as opposed to it still being on its way.
     */
    public boolean hasFailed()
    {
        return initializationFailed;
    }

    /**
     * Check if the database is initialized.
     */
    public boolean isInitialized()
    {
        return initialized;
    }

    /**
     * Get the database adapter.
     */
    public DatabaseAdapter getAdapter()
    {
        return adapter;
    }

    /**
     * Get the connection handler.
     */
    public ConnectionHandler getConnectionHandler()
    {
        return connectionHandler;
    }

    /**
     * Get the statement handler.
     */
    public StatementHandler getStatementHandler()
    {
        return statementHandler;
    }

    /**
     * Get the ban repository.
     */
    public BanRepository getBanRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getBanRepository();
    }

    /**
     * Get the permban repository.
     */
    public PermbanRepository getPermbanRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getPermbanRepository();
    }

    public StrikeRepository getStrikeRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getStrikeRepository();
    }

    public RankRepository getRankRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getRankRepository();
    }

    public TitleRepository getTitleRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getTitleRepository();
    }

    public ProtectedAreaRepository getProtectedAreaRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getProtectedAreaRepository();
    }

    public SavedFlagRepository getSavedFlagRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getSavedFlagRepository();
    }

    public PlayerRepository getPlayerRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getPlayerRepository();
    }

    public MigrationRepository getMigrationRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getMigrationRepository();
    }

    public PunishmentHistoryRepository getPunishmentHistoryRepository()
    {
        if (adapter == null || !punishmentHistorySqlReady)
        {
            return fallbackPunishmentHistoryRepository();
        }
        return adapter.getPunishmentHistoryRepository();
    }

    private PunishJsonFallback fallbackPunishmentHistoryRepository()
    {
        if (fallbackPunishmentHistoryRepository == null)
        {
            fallbackPunishmentHistoryRepository =
                    new PunishJsonFallback(new File(plugin.getDataFolder(), "punishment-history.json"));
        }
        return fallbackPunishmentHistoryRepository;
    }

    public void recordPunishment(Player target, CommandSender actor, String type, String reason, Long expiryAt, String source)
    {
        final String targetIp = target.getAddress() == null
                ? null
                : target.getAddress().getAddress().getHostAddress();
        final String actorUuid = actor instanceof Player playerActor
                ? playerActor.getUniqueId().toString()
                : null;
        final List<String> ips = targetIp == null ? List.of() : List.of(targetIp);

        recordPunishmentAsync(new PunishmentHistoryEntry(
                0L,
                target.getUniqueId().toString(),
                target.getName(),
                actorUuid,
                actor == null ? "TotalFreedom" : actor.getName(),
                type,
                reason,
                System.currentTimeMillis(),
                expiryAt,
                source,
                ips,
                null,
                null));
    }

    /**
     * Records off the main thread. A punishment issued by name against someone offline (a
     * {@code /banname}, or {@code /ban} on a player who already left) has no UUID yet, so it's
     * looked up from their stored record here, where the lookup can't stall the server; without
     * one it would never count toward points.
     * <p>
     * Recording and the points check run one entry at a time, so two punishments landing together
     * each see the total as it was right after their own entry, and the review alert goes out once.
     */
    public void recordPunishmentAsync(PunishmentHistoryEntry entry)
    {
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () ->
        {
            synchronized (punishmentLock)
            {
                try
                {
                    final PunishmentHistoryRepository repo = getPunishmentHistoryRepository();
                    final PunishmentHistoryEntry resolved = withKnownTarget(entry);
                    if (isStaffTarget(resolved))
                    {
                        return;
                    }

                    repo.recordPunishment(resolved);
                    PunishmentPoints.checkThreshold(plugin, repo, resolved);
                }
                catch (SQLException | IllegalStateException ex)
                {
                    FLog.warn("Failed to record punishment history", ex);
                }
            }
        });
    }

    /**
     * Get the per-player economy balance repository.
     */
    public EconomyRepository getEconomyRepository()
    {
        if (adapter == null)
        {
            throw new IllegalStateException("Database not initialized");
        }
        return adapter.getEconomyRepository();
    }

    /**
     * Snapshot of live connection pool and fairness-queue health, or {@code null} if the
     * database isn't initialized.
     */
    public ConnectionHandler.PoolStats getPoolStats()
    {
        if (!initialized || connectionHandler == null)
        {
            return null;
        }
        return connectionHandler.getPoolStats();
    }

    /**
     * Get the database type.
     */
    public DatabaseType getDatabaseType()
    {
        if (connectionHandler == null)
        {
            return DatabaseType.SQLITE; // Default
        }
        return connectionHandler.getSqlProperties().getDatabaseType();
    }

    private void fireReady()
    {
        readyFired = true;
        readyCallbacks.forEach(callback -> FTask.run("FreedomDatabase/readyCallback", callback));
        readyCallbacks.clear();
    }

    private void migratePunishmentHistory() throws SQLException
    {
        final PunishJsonFallback fallback = fallbackPunishmentHistoryRepository();
        final PunishmentHistoryRepository sqlRepository = adapter.getPunishmentHistoryRepository();
        final int migratedCount = fallback.migrateTo(sqlRepository);
        if (migratedCount > 0)
        {
            FLog.info("Migrated {} punishment history entries from JSON to SQL", migratedCount);
        }
    }

    /**
     * {@code entry} with the UUID of whoever last joined under its target name, when it came
     * without one. Left as it is when the name was never seen.
     */
    private PunishmentHistoryEntry withKnownTarget(PunishmentHistoryEntry entry) throws SQLException
    {
        if (entry.targetUuid() != null || entry.targetName() == null || !punishmentHistorySqlReady)
        {
            return entry;
        }

        return getPlayerRepository().findByUsername(entry.targetName())
                                    .map(data -> entry.withTargetUuid(data.getUuid().toString()))
                                    .orElse(entry);
    }

    private boolean isStaffTarget(PunishmentHistoryEntry entry)
    {
        return plugin.players().getStaff().stream()
                     .filter(PlayerData::isActiveStaff)
                     .anyMatch(staff -> entry.targetUuid() != null
                             ? staff.getUuid().toString().equalsIgnoreCase(entry.targetUuid())
                             : entry.targetName() != null && staff.getUsername().equalsIgnoreCase(entry.targetName()));
    }
}
