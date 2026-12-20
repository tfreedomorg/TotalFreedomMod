package me.totalfreedom.api.sql;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public interface IFreedomDatabase
{
    /**
     * Register {@code callback} to run on the main thread once the database is up and its YAML
     * migrations have finished, or immediately if that has already happened. Callbacks run in
     * registration order and are skipped entirely if the database never comes up.
     * <p>
     * Main thread only.
     */
    void whenReady(Runnable callback);

    /**
     * Check if the database is initialized.
     */
    boolean isInitialized();

    /**
     * Records a punishment for {@code target}, attributing it to {@code actor} (or "TotalFreedom"
     * if console/null), asynchronously.
     */
    void recordPunishment(Player target, CommandSender actor, String type, String reason, Long expiryAt, String source);

    /**
     * Get the database type.
     */
    DatabaseType getDatabaseType();
}
