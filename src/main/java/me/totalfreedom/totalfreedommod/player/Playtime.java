package me.totalfreedom.totalfreedommod.player;

import java.time.Duration;

/**
 * Time a player has spent on the server, and how much of it they were AFK.
 */
public record Playtime(Duration total, Duration afk)
{
    public Duration active()
    {
        return total.minus(afk);
    }
}
