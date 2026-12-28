package me.totalfreedom.totalfreedommod.rank;

import me.totalfreedom.api.title.ITitle;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.api.rank.IRankManager;
import me.totalfreedom.api.rank.RankRole;
import me.totalfreedom.api.rank.TeamStyle;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import io.papermc.paper.event.player.AsyncChatEvent;

import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.api.display.Displayable;
import me.totalfreedom.totalfreedommod.sql.PersistenceQueue;
import me.totalfreedom.totalfreedommod.sql.adapter.RankRepository;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.title.Title;
import me.totalfreedom.totalfreedommod.util.*;

import com.google.common.base.Function;
import com.google.common.collect.Maps;
import com.google.gson.reflect.TypeToken;

public class RankManager extends FreedomService implements IRankManager
{
    public static final String RANKS_FILENAME = "ranks.json";

    /**
     * The value {@link #SENIOR_STATUS_NODE} held before it was renamed to
     * {@code tfm.internal.senior}, kept only so {@link #migrateSeniorMarker(CustomRank)} can
     * recognise a rank that already qualified as senior under it.
     */
    private static final String LEGACY_SENIOR_STATUS_NODE = "tfm.admin.senior.status";

    /**
     * The node that marked a rank as admin before admin standing became the
     * {@link RankRegistry#ADMIN_MARKER} marker, kept only so {@link #migrateAdminMarker(CustomRank)}
     * can carry a rank that still holds it over.
     */
    private static final String LEGACY_ADMIN_STATUS_NODE = "tfm.internal.admin";

    private static final Type RANK_MAP_TYPE = new TypeToken<Map<String, CustomRank>>() {}.getType();
    private static final long SHUTDOWN_FLUSH_TIMEOUT_MS = 10L * 1000L;

    /**
     * The node that marks a rank as admin-tier. Admin standing is a marker granted by
     * {@code ranks.json} rather than a fixed tier, so a defined rank can hold it and a
     * rename or re-tier of the shipped ranks does not strand this check.
     */
    public static final String ADMIN_STATUS_NODE = RankRegistry.ADMIN_MARKER;

    /**
     * The node that marks a rank as senior, granted the same way as {@link #ADMIN_STATUS_NODE}.
     */
    public static final String SENIOR_STATUS_NODE = "tfm.internal.senior";

    /**
     * All custom ranks, keyed by ID.
     */
    private final Map<String, CustomRank> customRanks = Maps.newLinkedHashMap();

    /**
     * Resolves senders to ranks and permission nodes to the tier they require. Reads
     * {@link #customRanks} live, so a reload is visible without rebuilding it.
     */
    private final RankRegistry registry;

    /**
     * File for storing custom ranks.
     */
    private final File ranksFile = new File(plugin.getDataFolder(), RANKS_FILENAME);

    private final PersistenceQueue writes = new PersistenceQueue("rank");

    private boolean usingSql = false;

    /**
     * Chat input handler for interactive menus.
     */
    private final ChatInputHandler chatInputHandler = new ChatInputHandler();

    public RankManager(FreedomPlugin plugin)
    {
        super(plugin);
        this.registry = new RankRegistry(plugin, customRanks);
    }

    /**
     * The rank registry, which is the only supported way to ask what rank something holds or what
     * tier a permission node requires.
     */
    public RankRegistry getRegistry()
    {
        return registry;
    }

    private BukkitRunnable persistentMonitorTask = null;

    @Override
    public void onStart()
    {
        loadRanks();
        plugin.database().whenReady(this::loadRanks);

        // Other plugins ask whether a player is admin through this service. Guava's Function, as the
        // admin list registered it, so existing lookups keep finding it.
        server.getServicesManager().register(Function.class, (Function<Player, Boolean>) this::isAdmin, plugin, ServicePriority.Normal);

        if (plugin.consoleSenders() != null)
        {
            plugin.consoleSenders().load();
        }

        server.getScheduler().runTask(plugin, this::updateAllPlayerTeams);

        // Start persistent monitor if enabled
        if (ConfigEntry.AUTO_OP_ENABLED.getBoolean() && ConfigEntry.AUTO_OP_PERSISTENT_MONITOR.getBoolean())
        {
            startPersistentMonitor();
        }
    }

    @Override
    public void onStop()
    {
        // Save ranks before shutdown, then let the queue drain: a queued write landing after
        // the flush would restore a stale snapshot.
        saveRanks();
        awaitPendingWrites(SHUTDOWN_FLUSH_TIMEOUT_MS);

        // Stop persistent monitor
        if (persistentMonitorTask != null)
        {
            persistentMonitorTask.cancel();
            persistentMonitorTask = null;
        }

        // Clear chat input handlers
        chatInputHandler.clearAll();
    }

    /**
     * Load custom ranks from SQL, falling back to ranks.json. Never blocks: the SQL read runs
     * off-thread and its result is applied back on the main thread, so this is safe from a
     * command handler as well as from startup.
     */
    public void loadRanks()
    {
        if (plugin.database() != null && plugin.database().isInitialized())
        {
            loadFromSqlAsync();
            return;
        }

        loadFromJsonOrDefaults();
    }

    private void loadFromSqlAsync()
    {
        final RankRepository repo = plugin.database().getRankRepository();
        plugin.database().readAsync("RankManager/loadFromSql", repo.loadAllAsync(),
                loaded -> applyLoadedRanks(repo, loaded),
                () ->
                {
                    usingSql = false;
                    loadFromJsonOrDefaults();
                });
    }

    private void applyLoadedRanks(final RankRepository repo, final Map<String, CustomRank> loaded)
    {
        usingSql = true;

        if (loaded.isEmpty() && !ranksFile.exists())
        {
            installBundledRanks();

            // The bundled set only reached memory. Push it so a database that started empty ends
            // up holding the shipped ranks rather than staying empty until someone edits one.
            saveRanks();
            plugin.players().cleanUpAfterSqlLoad();
            return;
        }

        customRanks.clear();
        customRanks.putAll(loaded);
        selfHealLegacyMarkers();
        resolveInheritance();
        updateAllPlayerTeams();
        refreshConsoleBindings();
        FLog.info("Loaded {} custom ranks from SQL database.", customRanks.size());

        reconcileFromJsonIfNewer(repo);
        plugin.players().cleanUpAfterSqlLoad();
    }

    public boolean isUsingSql()
    {
        return usingSql;
    }

    /**
     * Re-resolve the console whitelist against the rank set that is now in memory.
     * <p>
     * The first read happens before this service starts, when no custom ranks are loaded,
     * so bindings that name one are skipped with a warning. {@code onStart} rereads it
     * once the JSON ranks are in, but the swap to SQL and the snapshot reconcile both
     * land later and asynchronously, and until now neither told the registry that the
     * ranks had changed.
     */
    private void refreshConsoleBindings()
    {
        if (plugin.consoleSenders() != null)
            plugin.consoleSenders().load();
    }

    private void loadFromJsonOrDefaults()
    {
        if (!ranksFile.exists())
        {
            installBundledRanks();
            return;
        }

        loadFromJson();
    }

    /**
     * Writes the {@code ranks.json} bundled with the plugin into the data folder and loads it.
     * <p>
     * Ranks are defined entirely by that file; nothing in code knows a default tier any more, so a
     * first run copies the shipped definitions rather than synthesising them. If the resource is
     * somehow missing the registry is left empty, which denies every guarded command instead of
     * inventing ranks that the team never approved.
     */
    private void installBundledRanks()
    {
        try
        {
            plugin.saveResource(RANKS_FILENAME, false);
        }
        catch (IllegalArgumentException ex)
        {
            FLog.error("No bundled {} to install", RANKS_FILENAME, ex);
            return;
        }

        if (!ranksFile.exists())
        {
            FLog.error("Could not install a default {}; all guarded commands will be denied.", RANKS_FILENAME);
            return;
        }

        FLog.info("Installed the default {}.", RANKS_FILENAME);
        loadFromJson();
    }

    private void loadFromJson()
    {
        customRanks.clear();
        try
        {
            customRanks.putAll(readJsonRanks());
        }
        catch (IOException ex)
        {
            FLog.error("Could not read {}", RANKS_FILENAME, ex);
        }

        selfHealLegacyMarkers();
        resolveInheritance();
        updateAllPlayerTeams();
        FLog.info("Loaded {} custom ranks.", customRanks.size());
    }

    private Map<String, CustomRank> readJsonRanks() throws IOException
    {
        try (FileReader reader = new FileReader(ranksFile))
        {
            return stampIds(JsonUtil.GSON.fromJson(reader, RANK_MAP_TYPE));
        }
    }

    /**
     * Re-files deserialised ranks under their own normalised id.
     * <p>
     * A JSON entry carries its id as the key it sits under rather than as a field, so a freshly
     * deserialised rank has none. Stamping it here and re-keying the map on the result keeps the
     * key and the rank's own id in agreement even where normalisation rewrites the key.
     */
    private static Map<String, CustomRank> stampIds(final Map<String, CustomRank> loaded)
    {
        if (loaded == null)
            return Maps.newLinkedHashMap();

        final Map<String, CustomRank> keyed = Maps.newLinkedHashMap();

        loaded.forEach((key, rank) ->
        {
            rank.assignId(key);
            keyed.put(rank.getId(), rank);
        });

        return keyed;
    }

    /**
     * If ranks.json was written more recently than the database's last update, re-import it into
     * SQL. The comparison and the re-import both ride the write queue off the main thread.
     * <p>
     * The import replaces the table rather than merging into it, so a rank deleted from the file is
     * deleted from SQL as well. An empty or unreadable file is ignored.
     */
    private void reconcileFromJsonIfNewer(final RankRepository repo)
    {
        if (!ranksFile.exists())
        {
            // Nothing to reconcile against, but SQL now has rows that no snapshot covers.
            writes.enqueue(writeJsonAsync());
            return;
        }

        final Map<String, CustomRank> jsonRanks;
        try
        {
            jsonRanks = readJsonRanks();
        }
        catch (IOException ex)
        {
            FLog.warn("Failed to read {}", RANKS_FILENAME);
            return;
        }

        if (jsonRanks.isEmpty())
        {
            writes.enqueue(writeJsonAsync());
            return;
        }

        final long fileModified = ranksFile.lastModified();

        writes.enqueue(Mono.fromCallable(() ->
              {
                  final Long sqlUpdatedAt = repo.getMaxUpdatedAt();
                  return FUtil.isSnapshotNewer(fileModified, sqlUpdatedAt);
              })
              .subscribeOn(Schedulers.boundedElastic())
              .filter(Boolean::booleanValue)
              .flatMap(ignored ->
              {
                FLog.info("{} is newer than the database; rebuilding it from the file's {} rank(s).",
                        RANKS_FILENAME, jsonRanks.size());
                return Flux.fromIterable(jsonRanks.values())
                           .concatMap(repo::save)
                           .then(repo.loadAllAsync())
                           .flatMapMany(existing -> Flux.fromIterable(existing.keySet()))
                           .filter(id -> !jsonRanks.containsKey(id))
                           .concatMap(repo::deleteAsync)
                           .then(plugin.database().syncMono("RankManager/applyReconciled", () -> applyReconciledRanks(jsonRanks)));
              })
              .onErrorResume(ex ->
              {
                  FLog.warn("Failed to reconcile {} into the database: {}", RANKS_FILENAME, ex.getMessage());
                  return Mono.empty();
              })
              .then());
    }

    private void applyReconciledRanks(final Map<String, CustomRank> jsonRanks)
    {
        customRanks.clear();
        customRanks.putAll(jsonRanks);
        selfHealLegacyMarkers();
        resolveInheritance();
        updateAllPlayerTeams();
        refreshConsoleBindings();
    }


    /**
     * Queue a write of every custom rank to SQL, followed by a refresh of the ranks.json
     * snapshot. Falls back to a JSON-only write when SQL is unavailable. Safe from a command
     * handler: the SQL round trips run off the main thread.
     */
    public void saveRanks()
    {
        if (!usingSql || plugin.database() == null || !plugin.database().isInitialized())
        {
            writes.enqueue(writeJsonAsync());
            return;
        }

        final RankRepository repo = plugin.database().getRankRepository();
        final List<CustomRank> snapshot = new ArrayList<>(customRanks.values());

        writes.enqueue(Flux.fromIterable(snapshot)
              .concatMap(rank -> repo.save(rank)
                                     .onErrorResume(ex ->
                                     {
                                         FLog.error("Could not save rank {} to SQL", rank.getId(), ex);
                                         return Mono.empty();
                                     }))
              .then(writeJsonAsync()));
    }

    /**
     * Wait for queued rank writes to land, up to {@code timeoutMs}.
     */
    public void awaitPendingWrites(long timeoutMs)
    {
        writes.await(timeoutMs);
    }

    private Mono<Void> writeJsonAsync()
    {
        final Map<String, CustomRank> snapshot = new LinkedHashMap<>(customRanks);
        return Mono.<Void>fromRunnable(() -> writeJson(snapshot))
                   .subscribeOn(Schedulers.boundedElastic());
    }

    private void writeJson(final Map<String, CustomRank> snapshot)
    {
        try (FileWriter writer = new FileWriter(ranksFile))
        {
            JsonUtil.GSON.toJson(snapshot, RANK_MAP_TYPE, writer);
        }
        catch (IOException ex)
        {
            FLog.error("Could not save {}: {}", RANKS_FILENAME, ex);
        }
    }

    /**
     * Flattens each rank's inherited permissions, then rebuilds the registry's permission index so
     * that it matches what the ranks now grant.
     */
    private void resolveInheritance()
    {
        customRanks.values()
                   .forEach(CustomRank::absorbLegacyAdmin);

        customRanks.values()
                   .forEach(rank -> rank.setResolvedPermissions(collectPermissions(rank, new HashSet<>())));
        registry.reindex();
    }

    /**
     * One-time self-heal for a server upgrading from before the admin marker and
     * {@code tfm.internal.senior} existed, run only right after ranks are populated from storage and
     * before the first {@link #resolveInheritance()} of that load. A rank that already qualified as
     * admin (it holds {@link #LEGACY_ADMIN_STATUS_NODE}) or senior (it already granted the old,
     * wildcarded {@link #LEGACY_SENIOR_STATUS_NODE}) is granted the node it now takes the place of,
     * so staff do not lose standing the moment this ships. A stored {@code admin: true} flag is
     * handled separately by {@link CustomRank#absorbLegacyAdmin()}.
     * <p>
     * Deliberately not folded into {@link #resolveInheritance()}: that method also runs after live
     * edits such as {@code /rankconfig remperm}, and re-granting the node a staff member just removed
     * would defeat the edit.
     */
    private void selfHealLegacyMarkers()
    {
        customRanks.values()
                   .forEach(rank -> rank.setResolvedPermissions(collectPermissions(rank, new HashSet<>())));
        registry.reindex();

        customRanks.values().forEach(rank ->
        {
            migrateAdminMarker(rank);
            migrateSeniorMarker(rank);
        });
    }

    private void migrateAdminMarker(CustomRank rank)
    {
        if (!rank.hasPermission(LEGACY_ADMIN_STATUS_NODE))
            return;

        FLog.info("Rank '{}' holds {}; replacing it with the {} marker.",
                rank.getId(), LEGACY_ADMIN_STATUS_NODE, ADMIN_STATUS_NODE);
        rank.removePermission(LEGACY_ADMIN_STATUS_NODE);
        rank.addPermission(ADMIN_STATUS_NODE);
    }

    private void migrateSeniorMarker(CustomRank rank)
    {
        if (rank.hasPermission(SENIOR_STATUS_NODE)
            || !registry.getTrie().grants(rank.getId(), LEGACY_SENIOR_STATUS_NODE))
            return;

        FLog.info("Rank '{}' already qualified as senior without the {} node; granting it automatically.",
                rank.getId(), SENIOR_STATUS_NODE);
        rank.addPermission(SENIOR_STATUS_NODE);
    }

    private Set<String> collectPermissions(CustomRank rank, Set<String> visited)
    {
        if (rank == null) 
            return Set.of();

        if (visited.contains(rank.getId()))
        {
            FLog.warn("Circular inheritance detected for rank: {}", rank.getId());
            return Set.of();
        }
        visited.add(rank.getId());

        Set<String> perms = new HashSet<>(rank.getPermissions());

        if (rank.getInheritFrom() != null)
        {
            CustomRank parent = customRanks.get(rank.getInheritFrom().toLowerCase());
            if (parent == null)
                FLog.warn("Rank '{}' inherits from non-existent rank: {}", rank.getId(), rank.getInheritFrom());
            else
                perms.addAll(collectPermissions(parent, visited));
        }

        return perms;
    }

    public CustomRank getCustomRank(String id)
    {
        if (id == null)
            return null;

        return customRanks.get(id.toLowerCase());
    }


    private CustomRank getAssignedAdminRank(Player player)
    {
        if (plugin.players().isImpostor(player))
            return null;

        return plugin.players().getVerifiedStaff(player)
                     .flatMap(PlayerData::getRankId)
                     .map(this::getCustomRank)
                     .orElse(null);
    }

    public void updatePlayerTeam(Player player)
    {
        // World access is cached for 30 seconds, so drop it or a rank change looks like it did nothing
        plugin.worlds().invalidateAccessCaches();

        if (isAdmin(player))
        {
            final PlayerData data = plugin.players().getData(player);

            if (data.isShushed())
                data.setShushed(false);
        }

        final Scoreboard scoreboard = server.getScoreboardManager().getMainScoreboard();
        final Team currentTeam = scoreboard.getEntryTeam(player.getName());

        // Team changes reach every client, and being in one shows a player is online, so a
        // vanished player is kept out of them all. Sundries draws their nametag for admins only.
        if (plugin.vanish().isVanished(player))
        {
            if (currentTeam != null)
                currentTeam.removeEntry(player.getName());

            return;
        }

        final TeamPlacement placement = teamPlacement(player);

        if (currentTeam != null && !currentTeam.getName().equals(placement.teamName()))
            currentTeam.removeEntry(player.getName());

        final Team team = Optional.ofNullable(scoreboard.getTeam(placement.teamName()))
                                  .orElseGet(() -> scoreboard.registerNewTeam(placement.teamName()));

        team.color(placement.style().color());
        team.prefix(placement.style().prefix());
        team.addEntry(player.getName());
    }

    @Override
    public TeamStyle getTeamStyle(Player player)
    {
        return teamPlacement(player).style();
    }

    /**
     * The team {@code player} belongs in and how it shows them: names take the color of the rank,
     * and a displayed title goes in the prefix.
     */
    private TeamPlacement teamPlacement(Player player)
    {
        final CustomRank rank = getAssignedAdminRank(player);
        final ITitle title = plugin.titles() == null || plugin.players().isImpostor(player)
                ? null
                : plugin.titles().getDisplayTitle(player);
        final boolean admin = rank != null && registry.hasMarker(rank, RankRegistry.ADMIN_TAG);

        final String rankTeamName = admin ? createTeamName(rank.getLevel(), rank.getId()) : DEFAULT_TEAM_NAME;
        final NamedTextColor color = admin ? rank.getColor() : NamedTextColor.WHITE;
        final int rankLevel = admin ? rank.getLevel() : 0;

        final String teamName = title == null ? rankTeamName : createTitleTeamName(rankTeamName, rankLevel, title);
        final Component prefix = title == null ? Component.empty() : title.getColoredTag().append(Component.space());

        return new TeamPlacement(teamName, new TeamStyle(color, prefix));
    }

    /**
     * Which main-scoreboard team a player goes in, and how that team shows them.
     */
    private record TeamPlacement(String teamName, TeamStyle style) {}

    private static final String DEFAULT_TEAM_NAME = "zz_default";

    /**
     * The tab list sorts teams by name. Rank teams start with {@code 1} so they follow every title
     * team, which starts with {@code 0}, and the two digits after it put higher levels first.
     */
    private static String createTeamName(final int level, final String id)
    {
        final String name = String.format("1%02d_%s",
                sortSlot(level),
                id.replaceAll("[^A-Za-z0-9_\\-]", "_"));

        return name.length() > 16 ? name.substring(0, 16) : name;
    }

    /**
     * A team name for one rank and title pair. Titles order by weight, then by the holder's rank
     * level, and a hash of the pair keeps each pair distinct within the 16 character limit.
     */
    private static String createTitleTeamName(final String rankTeamName, final int rankLevel, final ITitle title)
    {
        return String.format("0%02d%02d_%08x",
                sortSlot(title.getWeight()),
                sortSlot(rankLevel),
                (rankTeamName + "/" + title.getId()).hashCode());
    }

    private static int sortSlot(final int value)
    {
        return 99 - Math.max(0, Math.min(99, value));
    }

    /**
     * Orders players for listings: everyone displaying a title first, heaviest title first, then
     * everyone displaying their rank, highest level first. Ties fall back to rank level and then
     * name.
     */
    public Comparator<Player> byDisplayOrder()
    {
        return Comparator.comparing((Player player) -> !(getDisplay(player) instanceof Title))
                         .thenComparing(Comparator.comparingInt(this::titleWeight).reversed())
                         .thenComparing(Comparator.comparingInt(this::rankLevel).reversed())
                         .thenComparing(Player::getName, String.CASE_INSENSITIVE_ORDER);
    }

    private int titleWeight(final Player player)
    {
        return getDisplay(player) instanceof Title title ? title.getWeight() : 0;
    }

    private int rankLevel(final Player player)
    {
        final CustomRank rank = getEffectiveRank(player);

        return rank == null ? 0 : rank.getLevel();
    }

    public void updateAllPlayerTeams()
    {
        for (Player player : server.getOnlinePlayers())
        {
            updatePlayerTeam(player);
            player.updateCommands();
        }
    }

    /**
     * Get all custom ranks.
     */
    public Map<String, CustomRank> getCustomRanks()
    {
        return customRanks;
    }

    /**
     * Get custom ranks sorted by level.
     */
    public List<CustomRank> getCustomRanksSorted()
    {
        List<CustomRank> sorted = new ArrayList<>(customRanks.values());
        sorted.sort(Comparator.comparingInt(CustomRank::getLevel));
        return sorted;
    }

    public void setCustomRank(CustomRank rank)
    {
        customRanks.put(rank.getId(), rank);
        resolveInheritance();
        saveRanks();
        updateAllPlayerTeams();
    }

    /**
     * Remove a custom rank.
     */
    public boolean removeCustomRank(String id)
    {
        if (id == null)
            return false;

        final CustomRank removed = customRanks.remove(CustomRank.normalizeId(id));
        if (removed == null)
            return false;

        if (usingSql && plugin.database() != null && plugin.database().isInitialized())
        {
            writes.enqueue(plugin.database().getRankRepository()
                  .deleteAsync(removed.getId())
                  .onErrorResume(ex ->
                  {
                      FLog.error("Could not delete rank {} from SQL", removed.getId(), ex);
                      return Mono.empty();
                  })
                  .then());
        }

        resolveInheritance();
        saveRanks();
        updateAllPlayerTeams();

        return true;
    }

    /**
     * Check if a custom rank exists.
     */
    public boolean hasCustomRank(String id)
    {
        return customRanks.containsKey(id.toLowerCase());
    }

    /**
     * Whether {@code sender} may exercise an internal TFM permission node.
     * <p>
     * These are TFM's own nodes and are never registered with Bukkit 
     * because if we registered with Bukkit then OPs would have these nodes too.
     *
     * @param sender     the command sender
     * @param permission the internal node, for example {@code tfm.admin.ban}
     */
    public boolean hasPermission(CommandSender sender, String permission)
    {
        return registry.satisfies(sender, permission);
    }

    /**
     * Whether {@code sender} counts as admin.
     * <p>
     * Asked as a capability rather than as a sender-type or rank comparison, because no rank is
     * named in code any more: whichever ranks {@code ranks.json} grants {@link #ADMIN_STATUS_NODE}
     * to are the admin ones, including any custom definitions. Console resolves through the rank
     * system the same way (see {@code RankRole#CONSOLE_FLOOR}), so it needs no special case here.
     */
    public boolean isAdmin(CommandSender sender)
    {
        return hasPermission(sender, ADMIN_STATUS_NODE);
    }

    /**
     * Whether {@code sender} counts as a senior admin, asked the same way as {@link #isAdmin}.
     */
    public boolean isSeniorAdmin(CommandSender sender)
    {
        return hasPermission(sender, SENIOR_STATUS_NODE);
    }

    /**
     * The senior test applied to a rank id rather than a live sender, for staff who aren't online
     * to be asked.
     */
    public boolean grantsSeniorStatus(String rankId)
    {
        return registry.byId(rankId)
                       .map(rank -> registry.satisfies(rank, SENIOR_STATUS_NODE))
                       .orElse(false);
    }

    /**
     * Whether the rank {@code sender} acts at carries a marker, that is, holds
     * {@code tfm.marker.<tag>}. Like permissions, markers are internal and never registered with
     * Bukkit.
     *
     * @param sender the command sender
     * @param tag    the marker's meta tag, for example {@code admin}
     */
    public boolean hasMarker(CommandSender sender, String tag)
    {
        return registry.hasMarker(sender, tag);
    }

    /**
     * Check if sender has permission to manage ranks.
     */
    public boolean canManageRanks(CommandSender sender)
    {
        return hasPermission(sender, "tfm.manage.ranks");
    }

    /**
     * Get the chat input handler for interactive menus.
     */
    public ChatInputHandler getChatInputHandler()
    {
        return chatInputHandler;
    }

    /**
     * Inner class that handles chat input for interactive configuration menus.
     * Players can be registered to have their next chat message captured.
     */
    public class ChatInputHandler
    {
        /**
         * Map of player UUIDs to their pending input handlers.
         */
        private final Map<UUID, PendingInput> pendingInputs = new ConcurrentHashMap<>();

        /**
         * Register a player to capture their next chat message.
         *
         * @param player The player
         * @param prompt The prompt to show the player
         * @param callback The callback to invoke with the input
         * @param timeoutSeconds How long to wait before expiring (0 = no timeout)
         */
        public void awaitInput(Player player, Component prompt, Consumer<String> callback, int timeoutSeconds)
        {
            UUID uuid = player.getUniqueId();

            cancelInput(player);

            player.sendMessage(Component.empty());
            player.sendMessage(prompt);
            player.sendMessage(Component.text("Type your response in chat, or type 'cancel' to abort.")
                    .color(NamedTextColor.GRAY).decorate(TextDecoration.ITALIC));

            PendingInput pending = new PendingInput(callback, System.currentTimeMillis());
            pendingInputs.put(uuid, pending);

            if (timeoutSeconds > 0)
                new BukkitRunnable()
                {
                    @Override
                    public void run()
                    {
                        PendingInput current = pendingInputs.get(uuid);
                        if (current == pending)
                        {
                            pendingInputs.remove(uuid);
                            Player p = server.getPlayer(uuid);

                            if (p != null && p.isOnline())
                                p.sendMessage(Component.text("Input timed out.").color(NamedTextColor.RED));
                        }
                    }
                }.runTaskLater(plugin, timeoutSeconds * 20L);
        }

        /**
         * Cancel pending input for a player.
         */
        public void cancelInput(Player player)
        {
            pendingInputs.remove(player.getUniqueId());
        }

        /**
         * Check if a player has pending input.
         */
        public boolean hasPendingInput(Player player)
        {
            return pendingInputs.containsKey(player.getUniqueId());
        }

        /**
         * Process a chat message from a player.
         *
         * @param player The player
         * @param message The chat message
         * @return true if the message was consumed (pending input), false otherwise
         */
        public boolean processChat(Player player, String message)
        {
            UUID uuid = player.getUniqueId();
            PendingInput pending = pendingInputs.remove(uuid);

            if (pending == null)
                return false;

            // Check for cancel
            if (message.equalsIgnoreCase("cancel"))
            {
                player.sendMessage(Component.text("Input cancelled.").color(NamedTextColor.YELLOW));
                return true;
            }

            try
            {
                pending.callback().accept(message);
            }
            catch (Exception ex)
            {
                player.sendMessage(Component.text("Error processing input: " + ex.getMessage()).color(NamedTextColor.RED));
                FLog.warn("Error in chat input callback", ex);
            }

            return true;
        }

        /**
         * Clear all pending inputs.
         */
        public void clearAll()
        {
            pendingInputs.clear();
        }

        /**
         * Inner class representing pending input.
         */
        private record PendingInput(Consumer<String> callback, long timestamp)
        {
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerChat(AsyncChatEvent event)
    {
        Player player = event.getPlayer();

        if (chatInputHandler.hasPendingInput(player))
        {
            final String message = PlainTextComponentSerializer.plainText().serialize(event.message());

            FTask.run("chatInputHandler#processChat", () -> chatInputHandler.processChat(player, message));

            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event)
    {
        // Clean up pending inputs when player leaves
        chatInputHandler.cancelInput(event.getPlayer());

        ScoreboardManager manager = server.getScoreboardManager();

        Team team = manager.getMainScoreboard().getEntryTeam(event.getPlayer().getName());

        if (team != null)
            team.removeEntry(event.getPlayer().getName());
    }

    /**
     * Build an interactive menu button.
     */
    private Component buildButton(String text, String command, String tooltip)
    {
        return MessageUtils.parse(
                "<action><label></action>",
                MessageUtils.parsed("label", text),
                Placeholder.styling("action",
                        ClickEvent.runCommand(command),
                        HoverEvent.showText(Component.text(tooltip))));
    }

    /**
     * Build the main rank configuration menu.
     */
    public Component buildMainMenu()
    {
        final TextComponent.Builder builder = Component.text();

        builder.append(MessageUtils.parse("""

            <gold>═══════════════════════════════════
            <bold>         RANK CONFIGURATION</bold>
            ═══════════════════════════════════</gold>

            <yellow>Ranks (sorted by level):</yellow>
            """));

        // List ranks with edit buttons
        for (CustomRank rank : getCustomRanksSorted())
        {
            builder.append(MessageUtils.parse(
                    "<gray>  • </gray><tag> <name> <dark_gray>(Level <level>)</dark_gray> <edit> <delete><newline>",
                    MessageUtils.component("tag", rank.getColoredTag()),
                    MessageUtils.component("name", rank.getColoredName()),
                    Formatter.number("level", rank.getLevel()),
                    MessageUtils.component("edit", buildButton(
                            "<aqua>[Edit]</aqua>",
                            "/rankconfig edit " + rank.getId(),
                            "Click to edit " + rank.getName())),
                    MessageUtils.component("delete", buildButton(
                            "<red>[Delete]</red>",
                            "/rankconfig delete " + rank.getId(),
                            "Click to delete " + rank.getName()))));
        }

        // Actions
        builder.append(MessageUtils.parse("""

            <create>  <reload>
            <gold>═══════════════════════════════════</gold>
            """,
                MessageUtils.component("create", buildButton(
                        "<green><bold>[+ Create New Rank]</bold></green>",
                        "/rankconfig create",
                        "Click to create a new rank")),
                MessageUtils.component("reload", buildButton(
                        "<yellow>[Reload]</yellow>",
                        "/rankconfig reload",
                        "Reload ranks from file"))));

        return builder.build();
    }

    /**
     * Build the rank edit menu.
     */
    public Component buildEditMenu(CustomRank rank)
    {
        final TextComponent.Builder builder = Component.text();
        final String command = "/rankconfig set " + rank.getId() + " ";

        builder.append(MessageUtils.parse("""

            <aqua>═══════════════════════════════════</aqua>
            <white>  Editing: </white><tag> <name>
            <aqua>═══════════════════════════════════</aqua>

            """,
                MessageUtils.component("tag", rank.getColoredTag()),
                MessageUtils.component("name", rank.getColoredName())));

        builder.append(buildEditableProperty("Name", rank.getName(), command + "name"));
        builder.append(buildEditableProperty("Abbreviation", rank.getAbbreviation(), command + "abbreviation"));
        builder.append(buildEditableProperty("Prefix", rank.getPrefix() != null ? rank.getPrefix() : "(none)", command + "prefix"));
        builder.append(buildEditableProperty("Level", String.valueOf(rank.getLevel()), command + "level"));
        builder.append(buildEditableProperty("Color", rank.getColor().toString(), command + "color"));
        builder.append(buildEditableProperty("Determiner", rank.getDeterminer(), command + "determiner"));
        builder.append(buildEditableProperty("Inherit From", rank.getInheritFrom() != null ? rank.getInheritFrom() : "(none)", command + "inherit"));

        // Permissions section
        builder.append(MessageUtils.parse(
                "<newline><yellow>Permissions:</yellow> <add><newline>",
                MessageUtils.component("add", buildButton(
                        "<green>[+ Add]</green>",
                        command + "addperm",
                        "Add a permission"))));

        if (rank.getPermissions().isEmpty())
        {
            builder.append(MessageUtils.parse(
                    "<dark_gray><italic>  (none)</italic></dark_gray><newline>"));
        }
        else
        {
            for (String perm : rank.getPermissions())
            {
                builder.append(MessageUtils.parse(
                        "<gray>  • </gray><white><permission></white> <remove><newline>",
                        MessageUtils.unparsed("permission", perm),
                        MessageUtils.component("remove", buildButton(
                                "<red>[X]</red>",
                                command + "remperm " + perm,
                                "Remove this permission"))));
            }
        }

        builder.append(MessageUtils.parse("""

            <back>  <save>
            <aqua>═══════════════════════════════════</aqua>
            """,
                MessageUtils.component("back", buildButton(
                        "<gray>[← Back to List]</gray>",
                        "/rankconfig",
                        "Return to rank list")),
                MessageUtils.component("save", buildButton(
                        "<green>[Save & Close]</green>",
                        "/rankconfig save",
                        "Save changes"))));

        return builder.build();
    }

    /**
     * Build an editable property line.
     */
    private Component buildEditableProperty(String label, String value, String command)
    {
        return MessageUtils.parse("<gray>  <label>: </gray><value> <edit><newline>",
                MessageUtils.unparsed("label", label),
                MessageUtils.component("value", FUtil.colorizeWithLinks(value, NamedTextColor.WHITE)),
                MessageUtils.component("edit", buildButton(
                        "<aqua>[Edit]</aqua>",
                        command,
                        "Click to change " + label.toLowerCase(Locale.ROOT))));
    }

    private void startPersistentMonitor()
    {
        final int interval = ConfigEntry.AUTO_OP_MONITOR_INTERVAL.getInteger();
        if (interval <= 0)
        {
            return;
        }

        persistentMonitorTask = new BukkitRunnable()
        {
            @Override
            public void run()
            {
                if (!ConfigEntry.AUTO_OP_ENABLED.getBoolean())
                {
                    cancel();
                    return;
                }

                FTask.run("RankManager/autoOpMonitor", () ->
                {
                    for (Player player : server.getOnlinePlayers())
                    {
                        // Skip admins and players who should not be OP
                        if (isAdmin(player) || plugin.players().isImpostor(player))
                            continue;

                        // Re-OP players who lost OP status
                        if (!player.isOp())
                            ensureOp(player);
                    }
                });
            }
        };
        persistentMonitorTask.runTaskTimer(plugin, interval, interval);
    }

    /**
     * Ensures a player has OP status and aggressively refreshes permissions.
     * Used for auto-OP system to maintain OP status reliably.
     */
    private void ensureOp(Player player)
    {
        if (player == null || !player.isOnline())
            return;


        // Skip admins and impostors
        if (isAdmin(player) || plugin.players().isImpostor(player))
            return;

        // Only ensure OP if auto-OP is enabled
        if (!ConfigEntry.AUTO_OP_ENABLED.getBoolean())
            return;

        // Set OP if not already set
        if (!player.isOp())
            player.setOp(true);

        // Aggressively refresh permissions immediately
        try
        {
            player.recalculatePermissions();
        }
        catch (Exception ex)
        {
            // Ignore - some plugins may throw exceptions
        }

        // Schedule multiple delayed recalculations to catch plugins that cache late
        // This ensures WorldEdit, Essentials, etc. pick up the OP status
        for (long delay : new long[]{2L, 5L, 10L, 20L}) // 100ms, 250ms, 500ms, 1s
            new BukkitRunnable()
            {
                @Override
                public void run()
                {
                    if (player.isOnline() && !isAdmin(player) && !plugin.players().isImpostor(player))
                    {
                        try
                        {
                            player.recalculatePermissions();
                        }
                        catch (Exception ex)
                        {
                            // Ignore
                        }
                    }
                }
            }.runTaskLater(plugin, delay);
    }

    /**
     * The rank whose name, colour and tag should be shown for {@code sender}.
     * <p>
     * Display is not the same question as permission. A few identities are recognised here purely
     * so they read correctly in chat, and none of them grants anything: the impostor marker, the
     * hardcoded developer list, and the owners named in config. Each is honoured only when a rank
     * of that name actually exists in the registry, so a staff member who removes one simply gets the
     * sender's real rank instead.
     */
    public Displayable getDisplay(CommandSender sender)
    {
        if (!(sender instanceof Player player))
        {
            return registry.forSender(sender).orElse(null);
        }

        if (plugin.players().isImpostor(player))
        {
            return registry.byRole(RankRole.IMPOSTOR).orElse(null);
        }

        // A held title outranks the player's rank for display purposes: a title is the identity
        // people recognise ("Master Builder"), while the rank underneath is only what they may do.
        final Displayable title = plugin.titles() == null ? null : plugin.titles().getDisplayTitle(player);

        return title != null ? title : registry.forSender(player).orElse(null);
    }

    /**
     * Resolves the rank a sender actually acts at.
     * <p>
     * Delegates to {@link RankRegistry}, which is the single place that knows how a sender earns a
     * rank: an identified SSH or Discord session resolves to that admin's own profile, while a host
     * channel carries no identity and resolves to its {@code host_senders:} binding.
     *
     * @return the sender's effective rank, or {@code null} when none could be resolved
     */
    public CustomRank getEffectiveRank(CommandSender sender)
    {
        return registry.forSender(sender).orElse(null);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoinAutoOp(PlayerJoinEvent event)
    {
        final Player player = event.getPlayer();
        final boolean isAdmin = isAdmin(player);

        // Skip admins and impostors
        if (isAdmin || plugin.players().isImpostor(player))
        {
            return;
        }

        // Verify and ensure OP status with aggressive permission refresh
        // This runs at LOWEST priority to execute before other plugins
        if (ConfigEntry.AUTO_OP_ENABLED.getBoolean())
        {
            ensureOp(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        final Player player = event.getPlayer();

        updatePlayerTeam(player);

        if (plugin.players().isImpostor(player))
        {
            player.setOp(false);
            player.setGameMode(GameMode.SURVIVAL);
            player.getInventory().clear();
            plugin.players().getData(player).getFreezeData().setFrozen(true);

            final Component loginMsg = Component.text(String.format("%s is ", player.getName()), NamedTextColor.AQUA)
                                                .append(registry.byRole(RankRole.IMPOSTOR)
                                                                .map(CustomRank::getColoredLoginMessage)
                                                                .orElseGet(() -> Component.text("an Impostor", NamedTextColor.YELLOW)));
            FUtil.bcastMsg(loginMsg);
            plugin.services().require(DiscordBridge.class).relayLoginMessage(loginMsg);
            FUtil.bcastMsg("<red>Warning: <player> has been flagged as an impostor and has been frozen!",
                    Placeholder.unparsed("player", player.getName()));
            MessageUtils.send(player, "<red>This name belongs to a staff member. If that's you, ask an admin to verify you; otherwise please use another name.");

            server.getOnlinePlayers()
                  .stream()
                  .filter(this::isAdmin)
                  .forEach(admin -> MessageUtils.send(admin,
                            "<gray>[Verify] <white><player></white> joined on a staff record from an address it doesn't trust. If it's them, verify from console with <yellow>/saconfig add <player></yellow>.",
                            Placeholder.unparsed("player", player.getName())));

            plugin.services().require(DiscordBridge.class).offerImpostorVerification(player);
            return;
        }

        final boolean isAdmin = isAdmin(player);
        final boolean hasTitle = plugin.titles() != null && plugin.titles().getDisplayTitle(player) != null;
        final PlayerData playerData = plugin.players().getData(player);
        final Optional<String> savedLoginMessage = applicableLoginMessage(player, playerData);
        if (isAdmin || hasTitle || savedLoginMessage.isPresent())
        {
            final Component loginMsg = formatLoginMessage(player);
            if (!plugin.vanish().isVanished(player))
            {
                FUtil.bcastMsg(loginMsg);
                plugin.services().require(DiscordBridge.class).relayLoginMessage(loginMsg);
            }
        }

        if (isAdmin || hasTitle)
        {
            final Displayable display = getDisplay(player);
            // Skip rank tag when the player has a saved custom tag.
            final String savedTag = playerData.getSavedTag();
            if (savedTag == null)
            {
                String tagLegacy = MessageUtils.componentToLegacySection(display.getColoredTag());
                playerData.setTag(tagLegacy);
            }
        }
    }

    public Component formatLoginMessage(Player player)
    {
        final Displayable display = getDisplay(player);
        final Component defaultLoginMessage = Component.text(player.getName() + " is ")
                .color(NamedTextColor.AQUA)
                .append(display.getColoredLoginMessage());

        final PlayerData playerData = plugin.players().getData(player);
        final Optional<String> savedLoginMessage = applicableLoginMessage(player, playerData);
        if (savedLoginMessage.isEmpty())
            return defaultLoginMessage;

        String loginMessage = savedLoginMessage.get();
        if (loginMessage.contains("%name%")
                || loginMessage.contains("%rank%")
                || loginMessage.contains("%coloredrank%")
                || loginMessage.contains("%art%"))
        {
            loginMessage = loginMessage
                    .replace("%name%", "<name>")
                    .replace("%rank%", "<rank>")
                    .replace("%coloredrank%", "<colored_rank>")
                    .replace("%art%", "<article>");
            if (playerData.getStaffLoginMessage().filter(savedLoginMessage.get()::equals).isPresent())
                playerData.setStaffLoginMessage(loginMessage);
            else
                playerData.setLoginMessage(loginMessage);
            plugin.players().saveData(playerData);
        }

        return formatLoginMessage(player, loginMessage);
    }

    private Optional<String> applicableLoginMessage(Player player, PlayerData playerData)
    {
        if (playerData.isActiveStaff())
        {
            if (plugin.players().getVerifiedStaff(player).isEmpty())
                return Optional.empty();

            final Optional<String> staffMessage = playerData.getStaffLoginMessage();
            if (staffMessage.isPresent())
                return staffMessage;

            final Optional<String> legacyStaffMessage = playerData.getLoginMessage()
                    .filter(message -> !plugin.shop().ownsLoginMessage(player.getName(), message));
            if (legacyStaffMessage.isPresent())
            {
                playerData.setStaffLoginMessage(legacyStaffMessage.get());
                playerData.setLoginMessage(null);
                plugin.players().saveData(playerData);
                return legacyStaffMessage;
            }
        }

        return playerData.getLoginMessage()
                .filter(message -> plugin.shop().ownsLoginMessage(player.getName(), message));
    }

    public Component formatLoginMessage(Player player, String loginMessage)
    {
        final Displayable display = getDisplay(player);
        final String[] displayWords = PlainTextComponentSerializer.plainText()
                .serialize(display.getColoredLoginMessage())
                .trim()
                .split("\\s+", 2);
        final String displayArticle = displayWords.length == 0 || displayWords[0].isEmpty()
                ? "a"
                : displayWords[0];
        return MessageUtils.addLinks(
                MessageUtils.formatWithPlaceholders(
                        loginMessage,
                        Placeholder.unparsed("name", player.getName()),
                        Placeholder.unparsed("rank", display.getName()),
                        Placeholder.component("colored_rank", display.getColoredName()),
                        Placeholder.unparsed("article", displayArticle)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event)
    {
        final Player player = event.getPlayer();
        if (ConfigEntry.AUTO_OP_ENABLED.getBoolean() && !isAdmin(player) && !plugin.players().isImpostor(player))
        {
            // Re-verify OP after respawn
            ensureOp(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event)
    {
        final Player player = event.getPlayer();
        if (ConfigEntry.AUTO_OP_ENABLED.getBoolean() && !isAdmin(player) && !plugin.players().isImpostor(player))
        {
            // Re-verify OP after world change
            ensureOp(player);
        }
    }
}
