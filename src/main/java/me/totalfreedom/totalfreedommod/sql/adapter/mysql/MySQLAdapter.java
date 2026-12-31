package me.totalfreedom.totalfreedommod.sql.adapter.mysql;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.bukkit.Bukkit;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.sql.ConnectionHandler;
import me.totalfreedom.totalfreedommod.sql.StatementHandler;
import me.totalfreedom.totalfreedommod.sql.adapter.*;
import me.totalfreedom.totalfreedommod.sql.adapter.generic.*;
import me.totalfreedom.totalfreedommod.sql.adapter.sqlite.SQLitePunishmentHistoryRepository;
import me.totalfreedom.totalfreedommod.util.FLog;

/**
 * MySQL-specific database adapter.
 * Works with both MySQL and MariaDB as they share SQL syntax.
 * Uses MySQL-specific SQL features like:
 * - INT AUTO_INCREMENT for primary keys
 * - INSERT IGNORE for upsert operations
 * - Backtick (`) for identifier quoting
 * - DATETIME for timestamp columns
 * - LOWER() for case-insensitive comparisons (collation may also handle this)
 */
public class MySQLAdapter extends DatabaseAdapter
{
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

    public MySQLAdapter(FreedomPlugin plugin, ConnectionHandler connectionHandler, StatementHandler statementHandler)
    {
        super(plugin, connectionHandler, statementHandler);
    }

    // ============================================
    // SQL Dialect Methods
    // ============================================

    @Override
    public String autoIncrementSyntax()
    {
        return "INT AUTO_INCREMENT";
    }

    @Override
    public String primaryKeySyntax()
    {
        return "PRIMARY KEY";
    }

    @Override
    public String textType()
    {
        return "TEXT";
    }

    @Override
    public String timestampType()
    {
        return "DATETIME";
    }

    @Override
    public String booleanType()
    {
        return "TINYINT(1)";
    }

    @Override
    public String jsonType()
    {
        return "JSON";
    }

    @Override
    public String jsonParamPlaceholder()
    {
        return "?";
    }

    @Override
    public String insertIgnoreSyntax()
    {
        return "INSERT IGNORE";
    }

    @Override
    public String insertIgnoreSuffix()
    {
        return "";
    }

    @Override
    public String quoteIdentifier(String identifier)
    {
        return "`" + identifier + "`";
    }

    @Override
    public String currentTimestamp()
    {
        return "NOW()";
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
        return String.format("%s %s NOW()", columnRef, operator);
    }

    // MySQL's ON DUPLICATE KEY UPDATE infers the conflicting row from whatever key was violated.
    @Override
    public String upsertClause(String conflictColumn, String... updateColumns)
    {
        String assignments = Stream.of(updateColumns)
                                   .map(col -> String.format("%s = VALUES(%s)", col, col))
                                   .collect(Collectors.joining(", "));
        return String.format("ON DUPLICATE KEY UPDATE %s", assignments);
    }

    // ============================================
    // Migration Methods
    // ============================================

    @Override
    public void runMigrations() throws SQLException
    {
        FLog.info("[MySQL] Running database migrations...");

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

        FLog.info("[MySQL] Database migrations complete.");
    }

    private void createMigrationTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `migrations` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `version` VARCHAR(50) NOT NULL UNIQUE,
                `applied_at` DATETIME DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createBansTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `bans` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `uuid` VARCHAR(36),
                `username` VARCHAR(16),
                `banned_by` VARCHAR(16),
                `banned_by_uuid` VARCHAR(36),
                `reason` TEXT,
                `expire_at` DATETIME,
                `pending_duration_ms` BIGINT,
                `updated_at` DATETIME NOT NULL DEFAULT NOW(),
                INDEX `idx_bans_uuid` (`uuid`),
                INDEX `idx_bans_username` (`username`),
                INDEX `idx_bans_expire` (`expire_at`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("bans", "pending_duration_ms", "BIGINT");
        addColumnIfMissing("bans", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
    }

    private void createBanIpsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `ban_ips` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `ban_id` INT NOT NULL,
                `ip` VARCHAR(45) NOT NULL,
                UNIQUE KEY `uk_ban_ip` (`ban_id`, `ip`),
                INDEX `idx_ban_ips_ip` (`ip`),
                FOREIGN KEY (`ban_id`) REFERENCES `bans`(`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createPermbansTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `permbans` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `uuid` VARCHAR(36),
                `username` VARCHAR(16) NOT NULL,
                `reason` TEXT,
                `updated_at` DATETIME NOT NULL DEFAULT NOW(),
                INDEX `idx_permbans_uuid` (`uuid`),
                INDEX `idx_permbans_username` (`username`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("permbans", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
    }

    private void createPermbanIpsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `permban_ips` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `permban_id` INT NOT NULL,
                `ip` VARCHAR(45) NOT NULL,
                UNIQUE KEY `uk_permban_ip` (`permban_id`, `ip`),
                INDEX `idx_permban_ips_ip` (`ip`),
                FOREIGN KEY (`permban_id`) REFERENCES `permbans`(`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createStrikesTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `strikes` (
                `ip` VARCHAR(45) PRIMARY KEY,
                `strike_count` INT NOT NULL DEFAULT 0,
                `last_strike_unix` BIGINT NOT NULL DEFAULT 0,
                `last_username` VARCHAR(16),
                `created_at` DATETIME DEFAULT NOW(),
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("strikes", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
    }

    private void createRanksTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `ranks` (
                `id` VARCHAR(64) PRIMARY KEY,
                `name` VARCHAR(64) NOT NULL,
                `determiner` VARCHAR(8) NOT NULL DEFAULT 'a',
                `abbreviation` VARCHAR(16),
                `level` INT NOT NULL DEFAULT 0,
                `color` VARCHAR(32) NOT NULL DEFAULT 'white',
                `admin` TINYINT(1) NOT NULL DEFAULT 0,
                `prefix` VARCHAR(64),
                `inherit_from` VARCHAR(64),
                `roles` VARCHAR(255),
                `updated_at` DATETIME NOT NULL DEFAULT NOW(),
                INDEX `idx_ranks_level` (`level`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("ranks", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
        addColumnIfMissing("ranks", "roles", "VARCHAR(255)");
    }

    private void createRankPermissionsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `rank_permissions` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `rank_id` VARCHAR(64) NOT NULL,
                `permission` VARCHAR(128) NOT NULL,
                UNIQUE KEY `uk_rank_permission` (`rank_id`, `permission`),
                FOREIGN KEY (`rank_id`) REFERENCES `ranks`(`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createTitlesTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `titles` (
                `id` VARCHAR(64) PRIMARY KEY,
                `name` VARCHAR(64) NOT NULL,
                `determiner` VARCHAR(8) NOT NULL DEFAULT 'a',
                `abbreviation` VARCHAR(16),
                `color` VARCHAR(32) NOT NULL DEFAULT 'white',
                `prefix` VARCHAR(64),
                `weight` INT NOT NULL DEFAULT 0,
                `announce` TINYINT(1) NOT NULL DEFAULT 1,
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createTitlePermissionsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `title_permissions` (
                `id` INT AUTO_INCREMENT PRIMARY KEY,
                `title_id` VARCHAR(64) NOT NULL,
                `permission` VARCHAR(128) NOT NULL,
                UNIQUE KEY `uk_title_permission` (`title_id`, `permission`),
                FOREIGN KEY (`title_id`) REFERENCES `titles`(`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createProtectedAreasTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `protected_areas` (
                `uuid` VARCHAR(36) PRIMARY KEY,
                `name` VARCHAR(64) NOT NULL,
                `min_x` INT NOT NULL,
                `min_y` INT NOT NULL,
                `min_z` INT NOT NULL,
                `max_x` INT NOT NULL,
                `max_y` INT NOT NULL,
                `max_z` INT NOT NULL,
                `world_uuid` VARCHAR(36) NOT NULL,
                `owners_json` TEXT,
                `members_json` TEXT,
                `flags_json` TEXT,
                `entry_commands_json` TEXT,
                `exit_commands_json` TEXT,
                `blocked_commands_json` TEXT,
                `updated_at` DATETIME NOT NULL DEFAULT NOW(),
                INDEX `idx_protected_areas_name` (`name`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("protected_areas", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
        addColumnIfMissing("protected_areas", "owners_json", "TEXT");
        addColumnIfMissing("protected_areas", "members_json", "TEXT");
        addColumnIfMissing("protected_areas", "flags_json", "TEXT");
        addColumnIfMissing("protected_areas", "entry_commands_json", "TEXT");
        addColumnIfMissing("protected_areas", "exit_commands_json", "TEXT");
        addColumnIfMissing("protected_areas", "blocked_commands_json", "TEXT");
    }

    private void createSavedFlagsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `saved_flags` (
                `flag_name` VARCHAR(64) PRIMARY KEY,
                `enabled` TINYINT(1) NOT NULL DEFAULT 0,
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("saved_flags", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
    }

    private void createPlayerDataTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `player_data` (
                `uuid` CHAR(36) PRIMARY KEY,
                `username` VARCHAR(16) NOT NULL,
                `first_join_unix` BIGINT NOT NULL DEFAULT 0,
                `last_join_unix` BIGINT NOT NULL DEFAULT 0,
                `potion_spy_mode` VARCHAR(16) NOT NULL DEFAULT 'off',
                `command_spy_mode` VARCHAR(16) NOT NULL DEFAULT 'off',
                `command_spy_alert_sound` VARCHAR(128) NOT NULL DEFAULT 'entity.ender_dragon.growl',
                `command_spy_alert_regex` TEXT,
                `sign_spy_mode` VARCHAR(16) NOT NULL DEFAULT 'off',
                `book_spy_mode` VARCHAR(16) NOT NULL DEFAULT 'off',
                `muted` TINYINT(1) NOT NULL DEFAULT 0,
                `shushed` TINYINT(1) NOT NULL DEFAULT 0,
                `frozen` TINYINT(1) NOT NULL DEFAULT 0,
                `commands_blocked` TINYINT(1) NOT NULL DEFAULT 0,
                `join_leave_messages` TINYINT(1) NOT NULL DEFAULT 1,
                `strikes` INT NOT NULL DEFAULT 0,
                `saved_tag` TEXT,
                `nickname` TEXT,
                `ip` VARCHAR(45),
                `rank_id` VARCHAR(64),
                `admin_active` TINYINT(1) NOT NULL DEFAULT 1,
                `login_message` TEXT,
                `staff_login_message` TEXT,
                `discord_id` VARCHAR(32),
                `discord_identifier` VARCHAR(8),
                `trusted_ips` TEXT,
                `titles` TEXT,
                `displayed_title` TEXT,
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        addColumnIfMissing("player_data", "trusted_ips", "TEXT");
        addColumnIfMissing("player_data", "displayed_title", "TEXT");
        addColumnIfMissing("player_data", "staff_login_message", "TEXT");
        addColumnIfMissing("player_data", "shushed", "TINYINT(1) NOT NULL DEFAULT 0");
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

        addColumnIfMissing("players", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");
        addColumnIfMissing("players", "titles", "TEXT");
        addColumnIfMissing("players", "displayed_title", "TEXT");
        addColumnIfMissing("players", "potion_spy_mode", "VARCHAR(16) NOT NULL DEFAULT 'off'");
        addColumnIfMissing("players", "command_spy_alert_sound", "VARCHAR(128) NOT NULL DEFAULT 'entity.ender_dragon.growl'");
        addColumnIfMissing("players", "command_spy_alert_regex", "TEXT");
        addColumnIfMissing("players", "sign_spy_mode", "VARCHAR(16) NOT NULL DEFAULT 'off'");
        addColumnIfMissing("players", "book_spy_mode", "VARCHAR(16) NOT NULL DEFAULT 'off'");
        addColumnIfMissing("players", "join_leave_messages", "TINYINT(1) NOT NULL DEFAULT 1");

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

        addColumnIfMissing("admins", "custom_rank", "VARCHAR(64)");
        addColumnIfMissing("admins", "updated_at", "DATETIME NOT NULL DEFAULT NOW()");

        new GenericPlayerRepository(statementHandler, this).migrateLegacyStaff(tableExists("discord_links"), Bukkit.getServer().getServerConfig().isProxyOnlineMode());
    }

    @Override
    public boolean tableExists(final String table) throws SQLException
    {
        try (ResultSet rs = statementHandler.executeQuery(
                "SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?", table))
        {
            return rs.next();
        }
    }

    private void createEconomyPlayersTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `economy_players` (
                `username` VARCHAR(16) PRIMARY KEY,
                `uuid` VARCHAR(36) NOT NULL,
                `wallet_balance` BIGINT NOT NULL DEFAULT 0,
                `checking_balance` BIGINT NOT NULL DEFAULT 0,
                `savings_balance` BIGINT NOT NULL DEFAULT 0,
                `savings_accrued_at` BIGINT NOT NULL DEFAULT 0,
                `interest_earned` BIGINT NOT NULL DEFAULT 0,
                `shop_spent` BIGINT NOT NULL DEFAULT 0,
                `donation_credit` BIGINT NOT NULL DEFAULT 0,
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        // Balances used to be 32-bit. Re-stating a column that is already BIGINT changes nothing.
        statementHandler.executeUpdate("ALTER TABLE `economy_players` MODIFY COLUMN `wallet_balance` BIGINT NOT NULL DEFAULT 0");
        statementHandler.executeUpdate("ALTER TABLE `economy_players` MODIFY COLUMN `checking_balance` BIGINT NOT NULL DEFAULT 0");
        statementHandler.executeUpdate("ALTER TABLE `economy_players` MODIFY COLUMN `savings_balance` BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "savings_accrued_at", "BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "interest_earned", "BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "shop_spent", "BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_players", "donation_credit", "BIGINT NOT NULL DEFAULT 0");
    }

    private void createEconomyLoansTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `economy_loans` (
                `id` VARCHAR(36) PRIMARY KEY,
                `bank_id` VARCHAR(16) NOT NULL,
                `borrower_uuid` VARCHAR(36) NOT NULL,
                `borrower_name` VARCHAR(16) NOT NULL,
                `principal` BIGINT NOT NULL,
                `interest_rate` INT NOT NULL,
                `pay_interval` VARCHAR(16) NOT NULL,
                `installments` INT NOT NULL,
                `issued_at` BIGINT NOT NULL,
                `total_owed` BIGINT NOT NULL,
                `paid` BIGINT NOT NULL DEFAULT 0,
                `fees` BIGINT NOT NULL DEFAULT 0,
                `penalized_installments` INT NOT NULL DEFAULT 0,
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
    }

    private void createEconomyBankTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `economy_bank` (
                `id` VARCHAR(16) PRIMARY KEY,
                `name` VARCHAR(64) NOT NULL DEFAULT '',
                `checking_balance` BIGINT NOT NULL DEFAULT 0,
                `savings_balance` BIGINT NOT NULL DEFAULT 0,
                `apy_bps` INT NOT NULL DEFAULT 0,
                `mint_window_start` BIGINT NOT NULL DEFAULT 0,
                `minted_in_window` BIGINT NOT NULL DEFAULT 0,
                `previous_apy_bps` INT NOT NULL DEFAULT 0,
                `apy_changed_at` BIGINT NOT NULL DEFAULT 0,
                `updated_at` DATETIME NOT NULL DEFAULT NOW()
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        statementHandler.executeUpdate("ALTER TABLE `economy_bank` MODIFY COLUMN `checking_balance` BIGINT NOT NULL DEFAULT 0");
        statementHandler.executeUpdate("ALTER TABLE `economy_bank` MODIFY COLUMN `savings_balance` BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "name", "VARCHAR(64) NOT NULL DEFAULT ''");
        addColumnIfMissing("economy_bank", "apy_bps", "INT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "mint_window_start", "BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "minted_in_window", "BIGINT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "previous_apy_bps", "INT NOT NULL DEFAULT 0");
        addColumnIfMissing("economy_bank", "apy_changed_at", "BIGINT NOT NULL DEFAULT 0");
    }

    /**
     * Add a column to a table created before that column existed. Ignores the error
     * when the column is already present (MySQL has no ADD COLUMN IF NOT EXISTS
     * before 8.0.29, so this stays a try/catch like the rest of this file's migrations).
     */
    private void addColumnIfMissing(String table, String column, String definition)
    {
        try
        {
            statementHandler.executeUpdate(String.format("ALTER TABLE `%s` ADD COLUMN `%s` %s", table, column, definition));
        }
        catch (SQLException ignored)
        {
            // Column already exists.
        }
    }

    private void createPunishmentHistoryTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `punishment_history` (
                `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                `target_uuid` VARCHAR(36),
                `target_name` VARCHAR(255),
                `actor_uuid` VARCHAR(36),
                `actor_name` VARCHAR(255),
                `punishment_type` VARCHAR(64) NOT NULL,
                `reason` TEXT,
                `applied_at` BIGINT NOT NULL,
                `expires_at` BIGINT,
                `source` VARCHAR(64),
                INDEX `idx_punishment_history_target_uuid` (`target_uuid`, `applied_at` DESC, `id` DESC),
                INDEX `idx_punishment_history_target_name` (`target_name`),
                INDEX `idx_punishment_history_applied_at` (`applied_at` DESC, `id` DESC)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
        // Appeals revoke an entry rather than deleting it, so the record of what happened stays.
        addColumnIfMissing("punishment_history", "revoked_at", "BIGINT");
        addColumnIfMissing("punishment_history", "revoked_by", "VARCHAR(64)");
    }

    private void createPunishmentHistoryIpsTable() throws SQLException
    {
        String sql = """
            CREATE TABLE IF NOT EXISTS `punishment_history_ips` (
                `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                `history_id` BIGINT NOT NULL,
                `ip` VARCHAR(45) NOT NULL,
                UNIQUE KEY `uk_punishment_history_ip` (`history_id`, `ip`),
                INDEX `idx_punishment_history_ips_ip` (`ip`),
                FOREIGN KEY (`history_id`) REFERENCES `punishment_history`(`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;
        statementHandler.executeUpdate(sql);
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
