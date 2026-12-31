package me.totalfreedom.totalfreedommod.sql.adapter.sqlite;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Calendar;
import java.util.TimeZone;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.bukkit.Bukkit;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.sql.ConnectionHandler;
import me.totalfreedom.totalfreedommod.sql.StatementHandler;
import me.totalfreedom.totalfreedommod.sql.adapter.*;
import me.totalfreedom.totalfreedommod.sql.adapter.generic.*;
import me.totalfreedom.totalfreedommod.util.FLog;

/**
 * SQLite-specific database adapter.
 * Uses SQLite-specific SQL features like:
 * - INTEGER PRIMARY KEY AUTOINCREMENT for primary keys
 * - INSERT OR IGNORE for upsert operations
 * - TEXT for all string/timestamp columns
 * - LOWER() for case-insensitive comparisons
 */
public class SQLiteAdapter extends DatabaseAdapter
{
    /**
     * Constant stand-in for CURRENT_TIMESTAMP, which SQLite will not accept as the default of a
     * column added by ALTER TABLE. Rows carrying it are backfilled immediately after the column
     * is added.
     */
    private static final String EPOCH_TIMESTAMP = "1970-01-01 00:00:00";

    private BanRepository banRepository;
    private PermbanRepository permbanRepository;
    private StrikeRepository strikeRepository;
    private RankRepository rankRepository;
    private TitleRepository titleRepository;
    private ProtectedAreaRepository protectedAreaRepository;
    private SavedFlagRepository savedFlagRepository;
    private PlayerRepository playerRepository;
    private MigrationRepository migrationRepository;
    private EconomyRepository economyRepository;
    private PunishmentHistoryRepository punishmentHistoryRepository;

    public SQLiteAdapter(FreedomPlugin plugin, ConnectionHandler connectionHandler, StatementHandler statementHandler)
    {
        super(plugin, connectionHandler, statementHandler);
    }

    // ============================================
    // SQL Dialect Methods
    // ============================================

    @Override
    public String autoIncrementSyntax()
    {
        return "INTEGER PRIMARY KEY AUTOINCREMENT";
    }

    @Override
    public String primaryKeySyntax()
    {
        return ""; // Already included in autoIncrementSyntax for SQLite
    }

    @Override
    public String textType()
    {
        return "TEXT";
    }

    @Override
    public String timestampType()
    {
        return "TEXT"; // SQLite stores timestamps as TEXT (ISO format)
    }

    @Override
    public String booleanType()
    {
        return "INTEGER"; // SQLite uses 0/1 for boolean
    }

    @Override
    public String jsonType()
    {
        return "TEXT"; // No native JSON type; JSON1 extension functions operate on TEXT
    }

    @Override
    public String jsonParamPlaceholder()
    {
        return "?";
    }

    @Override
    public String insertIgnoreSyntax()
    {
        return "INSERT OR IGNORE";
    }

    @Override
    public String insertIgnoreSuffix()
    {
        return "";
    }

    @Override
    public String quoteIdentifier(String identifier)
    {
        return identifier; // SQLite doesn't require identifier quoting for simple names
    }

    @Override
    public String currentTimestamp()
    {
        return "CURRENT_TIMESTAMP";
    }

    /**
     * SQLite writes CURRENT_TIMESTAMP as UTC text with no zone, which the driver
     * would otherwise read in the JVM's timezone and place hours away from when
     * the row was actually written.
     */
    @Override
    public Long readTimestamp(final ResultSet rs, final int index) throws SQLException
    {
        final Timestamp ts = rs.getTimestamp(index, Calendar.getInstance(TimeZone.getTimeZone("UTC")));

        return ts != null ? ts.getTime() : null;
    }


    @Override
    public String timestampParamPlaceholder()
    {
        return "?";
    }

    @Override
    public String caseInsensitiveEquals(String columnRef, String paramPlaceholder)
    {
        return String.format("LOWER(%s) = LOWER(%s)", columnRef, paramPlaceholder);
    }

    @Override
    public String compareToNow(String columnRef, String operator)
    {
        // expire_at is stored as formatted TEXT; datetime() normalizes both sides for comparison.
        return String.format("datetime(%s) %s datetime('now')", columnRef, operator);
    }

    @Override
    public String upsertClause(String conflictColumn, String... updateColumns)
    {
        String assignments = Stream.of(updateColumns)
                .map(col -> String.format("%s = EXCLUDED.%s", col, col))
                .collect(Collectors.joining(", "));
        return String.format("ON CONFLICT(%s) DO UPDATE SET %s", conflictColumn, assignments);
    }

    // ============================================
    // Migration Methods
    // ============================================

    @Override
    public void runMigrations() throws SQLException
    {
        FLog.info("[SQLite] Running database migrations...");

        // Enable foreign keys for SQLite
        statementHandler.executeUpdate("PRAGMA foreign_keys = ON");

        createMigrationTable();
        createBansTable();
        createBanIpsTable();
        createPermbansTable();
        createPermbanIpsTable();
        createStrikesTable();
        createRanksTable();
        createRankPermissionsTable();
        createTitlesTable();
        createTitlePermissionsTable();
        createProtectedAreasTable();
        createSavedFlagsTable();
        createPlayerDataTable();
        migrateLegacyPlayersTable();
        migrateLegacyStaffTables();
        createEconomyPlayersTable();
        createEconomyBankTable();
        createEconomyLoansTable();
        createPunishmentHistoryTable();
        createPunishmentHistoryIpsTable();

        FLog.info("[SQLite] Database migrations complete.");
    }

    private void createMigrationTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS migrations (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                version TEXT NOT NULL UNIQUE,
                applied_at TEXT DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createBansTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS bans (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT,
                username TEXT,
                banned_by TEXT,
                banned_by_uuid TEXT,
                reason TEXT,
                expire_at TEXT,
                pending_duration_ms INTEGER,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("bans", "pending_duration_ms", "INTEGER");
        addTimestampColumnIfMissing("bans", "updated_at");

        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_bans_uuid ON bans(uuid)");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_bans_username ON bans(username)");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_bans_expire ON bans(expire_at)");
    }

    private void createBanIpsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS ban_ips (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ban_id INTEGER NOT NULL,
                ip TEXT NOT NULL,
                UNIQUE (ban_id, ip),
                FOREIGN KEY (ban_id) REFERENCES bans(id) ON DELETE CASCADE
            )
            """;
        statementHandler.executeUpdate(sql);
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_ban_ips_ip ON ban_ips(ip)");
    }

    /**
     * A permban is always keyed by username, ensure it's not null.
     */
    private void createPermbansTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS permbans (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT,
                username TEXT NOT NULL,
                reason TEXT,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addTimestampColumnIfMissing("permbans", "updated_at");

        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_permbans_uuid ON permbans(uuid)");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_permbans_username ON permbans(username)");
    }

    private void createPermbanIpsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS permban_ips (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                permban_id INTEGER NOT NULL,
                ip TEXT NOT NULL,
                UNIQUE (permban_id, ip),
                FOREIGN KEY (permban_id) REFERENCES permbans(id) ON DELETE CASCADE
            )
            """;
        statementHandler.executeUpdate(sql);
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_permban_ips_ip ON permban_ips(ip)");
    }

    private void createStrikesTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS strikes (
                ip TEXT PRIMARY KEY,
                strike_count INTEGER NOT NULL DEFAULT 0,
                last_strike_unix INTEGER NOT NULL DEFAULT 0,
                last_username TEXT,
                created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addTimestampColumnIfMissing("strikes", "updated_at");
    }

    private void createRanksTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS ranks (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                determiner TEXT NOT NULL DEFAULT 'a',
                abbreviation TEXT,
                level INTEGER NOT NULL DEFAULT 0,
                color TEXT NOT NULL DEFAULT 'white',
                admin INTEGER NOT NULL DEFAULT 0,
                prefix TEXT,
                inherit_from TEXT,
                roles TEXT,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addTimestampColumnIfMissing("ranks", "updated_at");
        addColumnIfMissing("ranks", "roles", "TEXT");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_ranks_level ON ranks(level)");
    }

    private void createRankPermissionsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS rank_permissions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                rank_id TEXT NOT NULL,
                permission TEXT NOT NULL,
                UNIQUE (rank_id, permission),
                FOREIGN KEY (rank_id) REFERENCES ranks(id) ON DELETE CASCADE
            )
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createTitlesTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS titles (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                determiner TEXT NOT NULL DEFAULT 'a',
                abbreviation TEXT,
                color TEXT NOT NULL DEFAULT 'white',
                prefix TEXT,
                weight INTEGER NOT NULL DEFAULT 0,
                announce INTEGER NOT NULL DEFAULT 1,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createTitlePermissionsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS title_permissions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title_id TEXT NOT NULL,
                permission TEXT NOT NULL,
                UNIQUE (title_id, permission),
                FOREIGN KEY (title_id) REFERENCES titles(id) ON DELETE CASCADE
            )
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createProtectedAreasTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS protected_areas (
                uuid TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                min_x INTEGER NOT NULL,
                min_y INTEGER NOT NULL,
                min_z INTEGER NOT NULL,
                max_x INTEGER NOT NULL,
                max_y INTEGER NOT NULL,
                max_z INTEGER NOT NULL,
                world_uuid TEXT NOT NULL,
                owners_json TEXT,
                members_json TEXT,
                flags_json TEXT,
                entry_commands_json TEXT,
                exit_commands_json TEXT,
                blocked_commands_json TEXT,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addTimestampColumnIfMissing("protected_areas", "updated_at");
        addColumnIfMissing("protected_areas", "owners_json", "TEXT");
        addColumnIfMissing("protected_areas", "members_json", "TEXT");
        addColumnIfMissing("protected_areas", "flags_json", "TEXT");
        addColumnIfMissing("protected_areas", "entry_commands_json", "TEXT");
        addColumnIfMissing("protected_areas", "exit_commands_json", "TEXT");
        addColumnIfMissing("protected_areas", "blocked_commands_json", "TEXT");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_protected_areas_name ON protected_areas(name)");
    }

    private void createSavedFlagsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS saved_flags (
                flag_name TEXT PRIMARY KEY,
                enabled INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addTimestampColumnIfMissing("saved_flags", "updated_at");
    }

    private void createPlayerDataTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS player_data (
                uuid TEXT PRIMARY KEY,
                username TEXT NOT NULL,
                first_join_unix INTEGER NOT NULL DEFAULT 0,
                last_join_unix INTEGER NOT NULL DEFAULT 0,
                potion_spy_mode TEXT NOT NULL DEFAULT 'off',
                command_spy_mode TEXT NOT NULL DEFAULT 'off',
                command_spy_alert_sound TEXT NOT NULL DEFAULT 'entity.ender_dragon.growl',
                command_spy_alert_regex TEXT,
                sign_spy_mode TEXT NOT NULL DEFAULT 'off',
                book_spy_mode TEXT NOT NULL DEFAULT 'off',
                muted INTEGER NOT NULL DEFAULT 0,
                shushed INTEGER NOT NULL DEFAULT 0,
                frozen INTEGER NOT NULL DEFAULT 0,
                commands_blocked INTEGER NOT NULL DEFAULT 0,
                join_leave_messages INTEGER NOT NULL DEFAULT 1,
                strikes INTEGER NOT NULL DEFAULT 0,
                saved_tag TEXT,
                nickname TEXT,
                ip TEXT,
                rank_id TEXT,
                admin_active INTEGER NOT NULL DEFAULT 1,
                login_message TEXT,
                staff_login_message TEXT,
                discord_id TEXT,
                discord_identifier TEXT,
                trusted_ips TEXT,
                titles TEXT,
                displayed_title TEXT,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("player_data", "trusted_ips", "TEXT");
        addColumnIfMissing("player_data", "displayed_title", "TEXT");
        addColumnIfMissing("player_data", "staff_login_message", "TEXT");
        addColumnIfMissing("player_data", "shushed", "INTEGER NOT NULL DEFAULT 0");
    }

    /**
     * Copies the username-keyed {@code players} table, if this database still has one, into
     * {@code player_data}. The old table is patched up to the last column layout first so it reads
     * the same whichever version created it.
     */
    private void migrateLegacyPlayersTable() throws SQLException
    {
        if (!tableExists("players"))
            return;

        addTimestampColumnIfMissing("players", "updated_at");
        addColumnIfMissing("players", "titles", "TEXT");
        addColumnIfMissing("players", "displayed_title", "TEXT");
        addColumnIfMissing("players", "potion_spy_mode", "TEXT NOT NULL DEFAULT 'off'");
        addColumnIfMissing("players", "command_spy_alert_sound", "TEXT NOT NULL DEFAULT 'entity.ender_dragon.growl'");
        addColumnIfMissing("players", "command_spy_alert_regex", "TEXT");
        addColumnIfMissing("players", "sign_spy_mode", "TEXT NOT NULL DEFAULT 'off'");
        addColumnIfMissing("players", "book_spy_mode", "TEXT NOT NULL DEFAULT 'off'");
        addColumnIfMissing("players", "join_leave_messages", "INTEGER NOT NULL DEFAULT 1");

        new GenericPlayerRepository(statementHandler, this).migrateLegacyTables();
    }

    /**
     * Moves the retired admins tables, if this database still has them, onto {@code player_data}.
     * The old table is patched up to the last column layout first so it reads the same whichever
     * version created it.
     */
    private void migrateLegacyStaffTables() throws SQLException
    {
        if (!tableExists("admins"))
            return;

        addColumnIfMissing("admins", "custom_rank", "TEXT");
        addTimestampColumnIfMissing("admins", "updated_at");

        new GenericPlayerRepository(statementHandler, this).migrateLegacyStaff(tableExists("discord_links"), Bukkit.getServer().getServerConfig().isProxyOnlineMode());
    }

    @Override
    public boolean tableExists(final String table) throws SQLException
    {
        try (ResultSet rs = statementHandler.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?", table))
        {
            return rs.next();
        }
    }

    private void createEconomyPlayersTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS economy_players (
                username TEXT PRIMARY KEY,
                uuid TEXT NOT NULL,
                wallet_balance INTEGER NOT NULL DEFAULT 0,
                checking_balance INTEGER NOT NULL DEFAULT 0,
                savings_balance INTEGER NOT NULL DEFAULT 0,
                savings_accrued_at INTEGER NOT NULL DEFAULT 0,
                interest_earned INTEGER NOT NULL DEFAULT 0,
                shop_spent INTEGER NOT NULL DEFAULT 0,
                donation_credit INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("economy_players", "savings_accrued_at", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "interest_earned", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "shop_spent", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "donation_credit", "INTEGER NOT NULL DEFAULT 0");
    }

    private void createEconomyLoansTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS economy_loans (
                id TEXT PRIMARY KEY,
                bank_id TEXT NOT NULL,
                borrower_uuid TEXT NOT NULL,
                borrower_name TEXT NOT NULL,
                principal INTEGER NOT NULL,
                interest_rate INTEGER NOT NULL,
                pay_interval TEXT NOT NULL,
                installments INTEGER NOT NULL,
                issued_at INTEGER NOT NULL,
                total_owed INTEGER NOT NULL,
                paid INTEGER NOT NULL DEFAULT 0,
                fees INTEGER NOT NULL DEFAULT 0,
                penalized_installments INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createEconomyBankTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS economy_bank (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL DEFAULT '',
                checking_balance INTEGER NOT NULL DEFAULT 0,
                savings_balance INTEGER NOT NULL DEFAULT 0,
                apy_bps INTEGER NOT NULL DEFAULT 0,
                mint_window_start INTEGER NOT NULL DEFAULT 0,
                minted_in_window INTEGER NOT NULL DEFAULT 0,
                previous_apy_bps INTEGER NOT NULL DEFAULT 0,
                apy_changed_at INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )
            """;
        statementHandler.executeUpdate(sql);
        // SQLite's INTEGER is already 64-bit, so only the columns added with multiple banks need adding.
        addColumnIfMissing("economy_bank", "name", "TEXT NOT NULL DEFAULT ''");
        addColumnIfMissing("economy_bank", "apy_bps", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "mint_window_start", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "minted_in_window", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "previous_apy_bps", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "apy_changed_at", "INTEGER NOT NULL DEFAULT 0");
    }

    /**
     * Add a column to a table created before that column existed. SQLite has no
     * ADD COLUMN IF NOT EXISTS, so presence is checked up front rather than by
     * swallowing the resulting error.
     */
    private void addColumnIfMissing(final String table, final String column, final String definition) throws SQLException
    {
        if (columnExists(table, column))
            return;

        statementHandler.executeUpdate(String.format("ALTER TABLE %s ADD COLUMN %s %s", table, column, definition));
    }

    /**
     * Add a missing timestamp column to a table created before that column existed.
     * SQLite rejects a non-constant default such as CURRENT_TIMESTAMP in ALTER TABLE ADD COLUMN,
     * so the column is added with a constant default and existing rows are then backfilled with
     * the current time.
     */
    private void addTimestampColumnIfMissing(final String table, final String column) throws SQLException
    {
        if (columnExists(table, column))
            return;

        statementHandler.executeUpdate(String.format("ALTER TABLE %s ADD COLUMN %s TEXT NOT NULL DEFAULT '%s'",
                table, column, EPOCH_TIMESTAMP));
        statementHandler.executeUpdate(String.format("UPDATE %s SET %s = CURRENT_TIMESTAMP", table, column));
    }

    private boolean columnExists(final String table, final String column) throws SQLException
    {
        try (ResultSet columns = statementHandler.executeQuery(String.format("PRAGMA table_info(%s)", table)))
        {
            while (columns.next())
            {
                if (column.equalsIgnoreCase(columns.getString("name")))
                    return true;
            }
        }
        return false;
    }

    private void createPunishmentHistoryTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS punishment_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                target_uuid TEXT,
                target_name TEXT,
                actor_uuid TEXT,
                actor_name TEXT,
                punishment_type TEXT NOT NULL,
                reason TEXT,
                applied_at INTEGER NOT NULL,
                expires_at INTEGER,
                source TEXT
            )
            """;
        statementHandler.executeUpdate(sql);
        // Appeals revoke an entry rather than deleting it, so the record of what happened stays.
        addColumnIfMissing("punishment_history", "revoked_at", "INTEGER");
        addColumnIfMissing("punishment_history", "revoked_by", "TEXT");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_punishment_history_target_uuid ON punishment_history(target_uuid, applied_at DESC, id DESC)");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_punishment_history_target_name ON punishment_history(target_name)");
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_punishment_history_applied_at ON punishment_history(applied_at DESC, id DESC)");
    }

    private void createPunishmentHistoryIpsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS punishment_history_ips (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                history_id INTEGER NOT NULL,
                ip TEXT NOT NULL,
                UNIQUE (history_id, ip),
                FOREIGN KEY (history_id) REFERENCES punishment_history(id) ON DELETE CASCADE
            )
            """;
        statementHandler.executeUpdate(sql);
        statementHandler.executeUpdate("CREATE INDEX IF NOT EXISTS idx_punishment_history_ips_ip ON punishment_history_ips(ip)");
    }

    // ============================================
    // Repository Getters
    // ============================================

    @Override
    public BanRepository getBanRepository()
    {
        if (banRepository == null)
        {
            banRepository = new GenericBanRepository(statementHandler, this);
        }
        return banRepository;
    }

    @Override
    public PermbanRepository getPermbanRepository()
    {
        if (permbanRepository == null)
        {
            permbanRepository = new GenericPermbanRepository(statementHandler, this);
        }
        return permbanRepository;
    }

    @Override
    public StrikeRepository getStrikeRepository()
    {
        if (strikeRepository == null)
        {
            strikeRepository = new GenericStrikeRepository(statementHandler, this);
        }
        return strikeRepository;
    }

    @Override
    public TitleRepository getTitleRepository()
    {
        if (titleRepository == null)
        {
            titleRepository = new GenericTitleRepository(statementHandler, this);
        }
        return titleRepository;
    }

    @Override
    public RankRepository getRankRepository()
    {
        if (rankRepository == null)
        {
            rankRepository = new GenericRankRepository(statementHandler, this);
        }
        return rankRepository;
    }

    @Override
    public ProtectedAreaRepository getProtectedAreaRepository()
    {
        if (protectedAreaRepository == null)
        {
            protectedAreaRepository = new GenericProtectedAreaRepository(statementHandler, this);
        }
        return protectedAreaRepository;
    }

    @Override
    public SavedFlagRepository getSavedFlagRepository()
    {
        if (savedFlagRepository == null)
        {
            savedFlagRepository = new GenericSavedFlagRepository(statementHandler, this);
        }
        return savedFlagRepository;
    }

    @Override
    public PlayerRepository getPlayerRepository()
    {
        if (playerRepository == null)
        {
            playerRepository = new GenericPlayerRepository(statementHandler, this);
        }
        return playerRepository;
    }

    @Override
    public MigrationRepository getMigrationRepository()
    {
        if (migrationRepository == null)
        {
            migrationRepository = new GenericMigrationRepository(statementHandler, this);
        }
        return migrationRepository;
    }

    @Override
    public EconomyRepository getEconomyRepository()
    {
        if (economyRepository == null)
        {
            economyRepository = new GenericEconomyRepository(statementHandler, this);
        }
        return economyRepository;
    }

    @Override
    public PunishmentHistoryRepository getPunishmentHistoryRepository()
    {
        if (punishmentHistoryRepository == null)
        {
            punishmentHistoryRepository = new SQLitePunishmentHistoryRepository(statementHandler);
        }
        return punishmentHistoryRepository;
    }
}
