package me.totalfreedom.totalfreedommod.player;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.FreedomService;

/**
 * How long players have spent on the server. The total is Minecraft's own play time statistic, so
 * it reaches back to before TFM read it. Minecraft doesn't track AFK time, so TFM counts that itself
 * and keeps it in the player's file, next to the statistic in the world folder.
 */
public class PlaytimeService extends FreedomService
{
    private static final long MILLIS_PER_TICK = 50L;
    private static final int UPDATE_TICKS = 20;

    private final NamespacedKey afkTicksKey;
    // Each player's playtime when they were last visible, or when they joined if they joined vanished.
    // It's what others see while they're vanished, since a number that keeps rising means they're online
    private final Map<UUID, Playtime> visiblePlaytime = new HashMap<>();
    private Optional<BukkitTask> updateTask = Optional.empty();

    public PlaytimeService(FreedomPlugin plugin)
    {
        super(plugin);
        this.afkTicksKey = new NamespacedKey(plugin, "afk_ticks");
    }

    @Override
    public void onStart()
    {
        // Players already online after a /tfm reload
        server.getOnlinePlayers().forEach(this::rememberPlaytime);

        updateTask = Optional.of(server.getScheduler().runTaskTimer(plugin, this::update,
                UPDATE_TICKS, UPDATE_TICKS));
    }

    @Override
    public void onStop()
    {
        updateTask.ifPresent(BukkitTask::cancel);
        updateTask = Optional.empty();
        visiblePlaytime.clear();
    }

    /**
     * @return The player's playtime, stopping at when they vanished if {@code viewer} can't see them.
     * Reads their files if they're offline.
     */
    public Playtime getPlaytime(CommandSender viewer, UUID uuid)
    {
        return Optional.ofNullable(server.getPlayer(uuid))
                       .filter(player -> !plugin.vanish().canSee(viewer, player))
                       .map(player -> visiblePlaytime.get(player.getUniqueId()))
                       .orElseGet(() -> readPlaytime(server.getOfflinePlayer(uuid)));
    }

    /**
     * @return The player's current playtime without vanish-aware visibility filtering.
     */
    public Playtime getPlaytime(UUID uuid)
    {
        return readPlaytime(server.getOfflinePlayer(uuid));
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        rememberPlaytime(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event)
    {
        visiblePlaytime.remove(event.getPlayer().getUniqueId());
    }

    private void rememberPlaytime(Player player)
    {
        visiblePlaytime.put(player.getUniqueId(), readPlaytime(player));
    }

    private Playtime readPlaytime(OfflinePlayer player)
    {
        // Despite its name, PLAY_ONE_MINUTE counts ticks
        final long totalTicks = player.getStatistic(Statistic.PLAY_ONE_MINUTE);
        final long afkTicks = player.getPersistentDataContainer()
                                    .getOrDefault(afkTicksKey, PersistentDataType.LONG, 0L);

        // Capped, in case the statistics were reset and the player's file wasn't
        return new Playtime(Duration.ofMillis(totalTicks * MILLIS_PER_TICK),
                Duration.ofMillis(Math.min(afkTicks, totalTicks) * MILLIS_PER_TICK));
    }

    /**
     * Counts AFK time, and notes each visible player's playtime in case they vanish before the next run.
     */
    private void update()
    {
        countAfkTime();

        server.getOnlinePlayers()
              .stream()
              .filter(player -> !plugin.vanish().isVanished(player))
              .forEach(this::rememberPlaytime);
    }

    /**
     * Counts in ticks, like the statistic, so the two still agree when the server lags.
     */
    private void countAfkTime()
    {
        server.getOnlinePlayers()
              .stream()
              .filter(player -> plugin.afk().isAfk(player))
              .map(Player::getPersistentDataContainer)
              .forEach(data -> data.set(afkTicksKey, PersistentDataType.LONG,
                      data.getOrDefault(afkTicksKey, PersistentDataType.LONG, 0L) + UPDATE_TICKS));
    }
}
