package me.totalfreedom.api.banning;

import java.util.Collection;
import java.util.Set;

public interface IBanManager
{
    /**
     * Populate the ban list from SQL where it is available and the JSON snapshot otherwise.
     * Never blocks: the SQL read runs off-thread and is applied back on the main thread.
     */
    void load();

    void awaitPendingWrites(long timeoutMs);

    Set<? extends IBan> getAllBans();

    Collection<? extends IBan> getIpBans();

    Collection<? extends IBan> getUsernameBans();

    /**
     * Blocking write of every ban record. Startup/shutdown only. Single-entry changes belong on
     * a queued save; whole-list changes reachable from a command or event handler belong on
     * {@link #saveAllAsync()}.
     */
    void saveAll();

    void saveAllAsync();

    IBan getByIp(String ip);

    IBan getByUsername(String username);

    IBan unbanIp(String ip);

    IBan unbanUsername(String username);

    boolean isIpBanned(String ip);

    boolean isUsernameBanned(String username);

    int purge();
}
