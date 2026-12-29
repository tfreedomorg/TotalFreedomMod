package me.totalfreedom.totalfreedommod.player;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.bukkit.Statistic;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.FreedomService;

/**
 * How long players have spent on the server, read from Minecraft's own play time statistic. The
 * statistic lives in the world folder, so it reaches back to before TFM read it.
 */
public class PlaytimeService extends FreedomService
{
    private static final long MILLIS_PER_TICK = 50L;

    // What a vanished player's playtime reads as, since a number that keeps rising means they're online
    private final Map<UUID, Integer> ticksAtJoin = new HashMap<>();

    public PlaytimeService(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        // Players already online after a /tfm reload
        server.getOnlinePlayers().forEach(this::rememberTicks);
    }

    @Override
    public void onStop()
    {
        ticksAtJoin.clear();
    }

    /**
     * @return The player's playtime, stopping at their last join if {@code viewer} can't see them.
     * Reads a file if they're offline.
     */
    public Duration getPlaytime(CommandSender viewer, UUID uuid)
    {
        final int ticks = Optional.ofNullable(server.getPlayer(uuid))
                                  .filter(player -> !plugin.vanish().canSee(viewer, player))
                                  .map(player -> ticksAtJoin.get(player.getUniqueId()))
                                  .orElseGet(() -> server.getOfflinePlayer(uuid).getStatistic(Statistic.PLAY_ONE_MINUTE));

        return Duration.ofMillis(ticks * MILLIS_PER_TICK);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        rememberTicks(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event)
    {
        ticksAtJoin.remove(event.getPlayer().getUniqueId());
    }

    private void rememberTicks(Player player)
    {
        // Despite its name, PLAY_ONE_MINUTE counts ticks
        ticksAtJoin.put(player.getUniqueId(), player.getStatistic(Statistic.PLAY_ONE_MINUTE));
    }
}
