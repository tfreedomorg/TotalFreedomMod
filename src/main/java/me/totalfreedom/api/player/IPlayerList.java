package me.totalfreedom.api.player;

import java.io.File;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

public interface IPlayerList
{
    /**
     * Data for every online player, keyed by UUID.
     */
    Map<UUID, ? extends IPlayerData> getDataMap();

    File getConfigFolder();

    /**
     * Queue a write of every loaded player record.
     */
    void save();

    void saveAsync();

    void clearSavedTag(Player player);

    boolean saveCurrentTag(Player player);

    String getIp(OfflinePlayer player);

    /**
     * The data for an online player, loading or creating it on first use. Safe off the main
     * thread. May not return null.
     */
    IPlayerData getData(Player player);

    /**
     * The live instance when this player is online, otherwise a fresh load. May return null.
     */
    IPlayerData getData(UUID uuid);

    /**
     * The live instance when {@code username} is online, otherwise the stored record that last
     * joined under that name. Names can change hands, so prefer {@link #getData(UUID)}. May
     * return null.
     */
    IPlayerData getData(String username);

    Collection<? extends IPlayerData> getAllData();

    Collection<? extends IPlayerData> getLoadedData();

    /**
     * Every record holding a staff rank, active or not, online or not.
     */
    Collection<? extends IPlayerData> getStaff();

    /**
     * When records share the name, an active one wins, then whoever joined last.
     */
    Optional<? extends IPlayerData> getStaffByName(String username);

    /**
     * Rebuilds the staff index from storage.
     */
    void reloadStaff();

    /**
     * The active staff member who trusts {@code ip}.
     */
    Optional<? extends IPlayerData> getStaffByIp(String ip);

    /**
     * As {@link #getStaffByIp(String)}, also matching on the first three octets.
     */
    Optional<? extends IPlayerData> getStaffByIpFuzzy(String ip);

    Optional<? extends IPlayerData> getStaffByDiscordId(String discordId);

    /**
     * {@code player}'s record when they hold an active staff rank and this session passes the
     * identity check; empty otherwise.
     */
    Optional<? extends IPlayerData> getVerifiedStaff(Player player);

    /**
     * The same test made at login, before there is a {@link Player} to ask.
     */
    boolean isVerifiedStaffLogin(UUID uuid, String ip);

    /**
     * Whether {@code player} is on an active staff record but this session fails the identity check.
     */
    boolean isImpostor(Player player);

    boolean isIdentityMatched(Player player);

    Set<Player> getOnlineStaff();

    void deactivateOldStaff(boolean verbose);

    /**
     * Runs the startup inactivity cleanup once the staff and the ranks have both loaded from SQL.
     * Called by whichever of the two reads finishes second; does nothing until both are in.
     */
    void cleanUpAfterSqlLoad();
}
