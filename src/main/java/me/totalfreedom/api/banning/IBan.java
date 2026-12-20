package me.totalfreedom.api.banning;

import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * A read-only view of a ban. It can cover a username, one or more IPs, or both.
 */
public interface IBan
{
    /**
     * @return The banned player's UUID, or {@code null} if it isn't known.
     */
    UUID getUuid();

    /**
     * @return The banned username, or {@code null} if an IP-only ban.
     */
    String getUsername();

    List<String> getIps();

    /**
     * @return The name of whoever issued the ban.
     */
    String getBy();

    /**
     * @return The reason given, or {@code null} if there wasn't one.
     */
    String getReason();

    /**
     * @return When the ban ends. Only meaningful when {@link #hasExpiry()} is true.
     */
    Date getExpiryDate();

    boolean hasUsername();

    boolean hasIps();

    boolean hasExpiry();

    boolean isExpired();
}
