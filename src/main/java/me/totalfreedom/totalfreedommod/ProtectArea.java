package me.totalfreedom.totalfreedommod;


import java.io.*;
import java.lang.reflect.Type;
import java.util.*;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientChangeGameMode;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientChatCommand;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientChatCommandUnsigned;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import me.totalfreedom.totalfreedommod.ProtectArea.ProtectedRegion.CantFindWorldException;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.sql.PersistenceQueue;
import me.totalfreedom.totalfreedommod.sql.adapter.ProtectedAreaRepository;
import me.totalfreedom.totalfreedommod.util.*;

import com.google.common.collect.Maps;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

public class ProtectArea extends FreedomService
{
    private static final long ITEM_SWEEP_RATE = 40L;
    private static final long SHUTDOWN_FLUSH_TIMEOUT_MS = 10L * 1000L;
    private static final Type PROTECTED_AREA_LIST_TYPE = new TypeToken<List<ProtectedRegion>>() {}.getType();

    public static final String DATA_FILENAME = "protectedareas.json";
    public static final String LEGACY_YAML_FILENAME = "protectedareas.yml";
    public static final String LEGACY_DATA_FILENAME = "protectedareas.dat";
    public static final double MAX_RADIUS = 50.0;
    private static final Set<String> ITEMIZER_LABELS = Set.of("itemizer", "ii", "it");
    private static final int ITEMIZER_SIGN_REACH = 20;

    private final Map<UUID, ProtectedRegion> areas = Maps.newConcurrentMap();

    private final PersistenceQueue writes = new PersistenceQueue("protected area");

    private File dataFile;
    private boolean usingSql = false;

    private BukkitTask itemSweepTask;
    private BukkitTask packetEventsRetryTask;
    private Object registeredPacketListener;
    private boolean stopped;

    public ProtectArea(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        dataFile = new File(plugin.getDataFolder(), DATA_FILENAME);

        load();
        plugin.database().whenReady(this::load);

        itemSweepTask = Bukkit.getScheduler().runTaskTimer(
            plugin, FTask.guard("ProtectArea/sweepItems", this::sweepItems), ITEM_SWEEP_RATE, ITEM_SWEEP_RATE);
        stopped = false;
        attemptPacketEventsRegistration(0);
    }

    /**
     * Populate the area list from SQL where it is available and the JSON snapshot otherwise.
     * Never blocks: the SQL read runs off-thread and is applied back on the main thread.
     */
    public void load()
    {
        if (dataFile == null)
            dataFile = new File(plugin.getDataFolder(), DATA_FILENAME);

        if (plugin.database() != null && plugin.database().isInitialized())
        {
            loadFromSqlAsync();
            return;
        }

        loadFromJsonOrLegacy();
    }

    private void loadFromSqlAsync()
    {
        final ProtectedAreaRepository repo = plugin.database().getProtectedAreaRepository();
        plugin.database().readAsync("ProtectArea/loadFromSql", repo.loadAllAsync(),
                            loaded -> applyLoadedAreas(repo, loaded),
                            () ->
                            {
                                usingSql = false;
                                loadFromJsonOrLegacy();
                            });
    }

    private void applyLoadedAreas(final ProtectedAreaRepository repo, final List<ProtectedRegion> loaded)
    {
        usingSql = true;

        if (loaded.isEmpty() && !dataFile.exists())
        {
            final File legacyFile = new File(plugin.getDataFolder(), LEGACY_DATA_FILENAME);
            if (legacyFile.exists())
                migrateLegacyData(legacyFile);

            return;
        }

        areas.clear();
        loaded.forEach(region -> areas.put(region.getUuid(), region));
        FLog.info("Loaded {} protected area(s) from SQL database.", areas.size());

        reconcileFromJsonIfNewer(repo);
    }

    private void loadFromJsonOrLegacy()
    {
        if (!dataFile.exists())
        {
            File legacyFile = new File(plugin.getDataFolder(), LEGACY_DATA_FILENAME);
            if (legacyFile.exists())
                migrateLegacyData(legacyFile);

            return;
        }

        loadFromJson();
    }

    private void loadFromJson()
    {
        areas.clear();
        try
        {
            readJsonAreas().forEach(region -> areas.put(region.getUuid(), region));
        }
        catch (IOException | JsonParseException ex)
        {
            FLog.error("Failed to read {}", DATA_FILENAME, ex);
        }
        FLog.info("Loaded {} protected area(s).", areas.size());
    }

    private List<ProtectedRegion> readJsonAreas() throws IOException
    {
        try (FileReader reader = new FileReader(dataFile))
        {
            List<ProtectedRegion> loaded = JsonUtil.GSON.fromJson(reader, PROTECTED_AREA_LIST_TYPE);
            return loaded != null ? loaded : new ArrayList<>();
        }
    }

    /**
     * If protectedareas.json was written more recently than the database's last update, re-import
     * it into SQL. The comparison and the re-import both ride the write queue off the main thread.
     */
    private void reconcileFromJsonIfNewer(final ProtectedAreaRepository repo)
    {
        if (!dataFile.exists())
        {
            // Nothing to reconcile against, but SQL now has rows that no snapshot covers.
            writes.enqueue(writeJsonAsync());
            return;
        }

        final List<ProtectedRegion> jsonAreas;
        try
        {
            jsonAreas = readJsonAreas();
        }
        catch (IOException | JsonParseException ex)
        {
            FLog.warn("Failed to read {}", DATA_FILENAME, ex);
            return;
        }

        final long fileModified = dataFile.lastModified();

        writes.enqueue(Mono.fromCallable(() ->
              {
                  final Long sqlUpdatedAt = repo.getMaxUpdatedAt();
                  return FUtil.isSnapshotNewer(fileModified, sqlUpdatedAt);
              })
              .subscribeOn(Schedulers.boundedElastic())
              .filter(Boolean::booleanValue)
              .flatMap(ignored ->
              {
                if (jsonAreas.isEmpty())
                {
                    FLog.info("{} is newer than the database; clearing SQL protected areas.",
                        DATA_FILENAME);
                    return repo.deleteAll()
                        .then(plugin.database().syncMono("ProtectArea/clearReconciled",
                            () -> areas.clear()));
                }

                FLog.info("{} is newer than the database; rebuilding it from the file's {} protected area(s).",
                        DATA_FILENAME, jsonAreas.size());
                final Set<UUID> keep = jsonAreas.stream()
                                                .map(ProtectedRegion::getUuid)
                                                .collect(Collectors.toSet());
                return Flux.fromIterable(jsonAreas)
                           .concatMap(repo::save)
                           .then(repo.loadAllAsync())
                           .flatMapMany(Flux::fromIterable)
                           .map(ProtectedRegion::getUuid)
                           .filter(uuid -> !keep.contains(uuid))
                           .concatMap(repo::deleteAsync)
                           .then(plugin.database().syncMono("ProtectArea/applyReconciled",
                                                         () ->
                                                         {
                                                            areas.clear();
                                                            jsonAreas.forEach(region -> areas.put(region.getUuid(), region));
                                                         }));
              })
              .onErrorResume(ex ->
              {
                  FLog.warn("Failed to reconcile {} into the database", DATA_FILENAME, ex);
                  return Mono.empty();
              })
              .then());
    }

    @SuppressWarnings("unchecked")
    private void migrateLegacyData(File legacyFile)
    {
        FLog.info("Migrating protected areas from legacy .dat format...");
        try (FileInputStream fis = new FileInputStream(legacyFile);
             ObjectInputStream ois = new ObjectInputStream(fis))
        {
            HashMap<String, SerializableProtectedRegion> legacyAreas =
                (HashMap<String, SerializableProtectedRegion>) ois.readObject();

            areas.clear();
            for (Map.Entry<String, SerializableProtectedRegion> entry : legacyAreas.entrySet())
            {
                final UUID uuid = UUID.fromString(entry.getKey());
                SerializableProtectedRegion legacy = entry.getValue();
                areas.put(uuid, new ProtectedRegion(
                    uuid,
                    UUID.randomUUID().toString(),
                    (int) (legacy.x - legacy.radius), (int) (legacy.y - legacy.radius), (int) (legacy.z - legacy.radius),
                    (int) (legacy.x + legacy.radius), (int) (legacy.y + legacy.radius), (int) (legacy.z + legacy.radius),
                    legacy.worldUUID.toString()
                ));
            }

            save();

            File oldFile = new File(legacyFile.getParent(), LEGACY_DATA_FILENAME + ".old");
            if (legacyFile.renameTo(oldFile))
                FLog.info("Migration complete. Legacy file renamed to {}", oldFile.getName());
            else
                FLog.warn("Migration complete but could not rename legacy file.");

        }
        catch (Exception ex)
        {
            FLog.error("Failed to migrate legacy protected areas data", ex);
        }
    }

    @Deprecated
    private void loadFromYaml(File file)
    {
        areas.clear();

        if (!file.exists())
            return;

        try
        {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection areasSection = config.getConfigurationSection("areas");

            if (areasSection == null)
                return;

            for (String id : areasSection.getKeys(false))
            {
                ConfigurationSection areaSection = areasSection.getConfigurationSection(id);
                if (areaSection == null)
                    continue;

                UUID uuid = UUID.fromString(id);
                String name = areaSection.getString("name");
                int minX = areaSection.getInt("min_x");
                int minY = areaSection.getInt("min_y");
                int minZ = areaSection.getInt("min_z");
                int maxX = areaSection.getInt("max_x");
                int maxY = areaSection.getInt("max_y");
                int maxZ = areaSection.getInt("max_z");
                String worldUUID = areaSection.getString("world");

                try
                {
                    areas.put(uuid, new ProtectedRegion(uuid, name, minX, minY, minZ, maxX, maxY, maxZ, worldUUID));
                }
                catch (CantFindWorldException ex)
                {
                    FLog.warn("Failed to find world", ex);
                }
            }
        }
        catch (Exception ex)
        {
            FLog.error("Failed to load protected areas", ex);
        }
    }

    @Override
    public void onStop()
    {
        if (itemSweepTask != null)
        {
            itemSweepTask.cancel();
            itemSweepTask = null;
        }
        stopped = true;
        if (packetEventsRetryTask != null)
        {
            packetEventsRetryTask.cancel();
            packetEventsRetryTask = null;
        }
        if (registeredPacketListener != null)
        {
            try
            {
                PacketEvents.getAPI().getEventManager()
                    .unregisterListener((PacketListenerCommon) registeredPacketListener);
            }
            catch (Throwable ex)
            {
                FLog.warn("[ProtectArea] Could not unregister the PacketEvents listener", ex);
            }
            registeredPacketListener = null;
        }

        // Let the queue drain first, then flush: a queued write landing after the flush would
        // restore a stale snapshot.
        save();
        awaitPendingWrites(SHUTDOWN_FLUSH_TIMEOUT_MS);
    }

    /**
     * Queue a write of every protected area to SQL, followed by a refresh of the
     * protectedareas.json snapshot. Falls back to a JSON-only write when SQL is unavailable.
     * Safe from a command handler: the SQL round trips run off the main thread.
     */
    public void save()
    {
        if (!usingSql || plugin.database() == null || !plugin.database().isInitialized())
        {
            writes.enqueue(writeJsonAsync());
            return;
        }

        final ProtectedAreaRepository repo = plugin.database().getProtectedAreaRepository();
        final List<ProtectedRegion> snapshot = new ArrayList<>(areas.values());

        writes.enqueue(repo.deleteAll()
                .thenMany(Flux.fromIterable(snapshot)
                    .concatMap(region -> repo.save(region)
                        .onErrorResume(ex ->
                        {
                            FLog.error("Could not save protected area {} to SQL", region.getName(), ex);
                            return Mono.empty();
                        })))
                .then(writeJsonAsync()));
    }

    /**
     * Wait for queued protected-area writes to land, up to {@code timeoutMs}.
     */
    public void awaitPendingWrites(long timeoutMs)
    {
        writes.await(timeoutMs);
    }

    private Mono<Void> writeJsonAsync()
    {
        final List<ProtectedRegion> snapshot = new ArrayList<>(areas.values());
        return Mono.<Void>fromRunnable(() -> writeJson(snapshot))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private void writeJson(final List<ProtectedRegion> snapshot)
    {
        if (dataFile == null)
            dataFile = new File(plugin.getDataFolder(), DATA_FILENAME);

        try (FileWriter writer = new FileWriter(dataFile))
        {
            JsonUtil.GSON.toJson(snapshot, PROTECTED_AREA_LIST_TYPE, writer);
        }
        catch (IOException ex)
        {
            FLog.error("Failed to save protected areas", ex);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockBreak(BlockBreakEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        final Location location = event.getBlock().getLocation();

        if (!canEdit(player, location, "block-break"))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockPlace(BlockPlaceEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        final Location location = event.getBlock().getLocation();

        if (!canEdit(player, location, "block-place"))
            event.setCancelled(true);
    }

    // Entity explosions (TNT, Creepers, Withers, etc.)
    @EventHandler(priority = EventPriority.NORMAL)
    public void onEntityExplode(EntityExplodeEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            event.blockList().removeIf(block ->
                isProtectedByFlag(block.getLocation(), "block-break", true));
    }

    // Block explosions (beds in nether, respawn anchors)
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockExplode(BlockExplodeEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            event.blockList().removeIf(block ->
                isProtectedByFlag(block.getLocation(), "block-break", true));
    }

    // Enderman picking up blocks, falling blocks, etc.
    @EventHandler(priority = EventPriority.NORMAL)
    public void onEntityChangeBlock(EntityChangeBlockEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                && isProtectedByFlag(event.getBlock().getLocation(), "block-place", true))
            event.setCancelled(true);
    }

    // Water/lava bucket placement
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBucketEmpty(PlayerBucketEmptyEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        if (!canEdit(player, event.getBlock().getLocation(), "interact"))
            event.setCancelled(true);
    }

    // Water/lava bucket removal
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBucketFill(PlayerBucketFillEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        if (!canEdit(player, event.getBlock().getLocation(), "interact"))
            event.setCancelled(true);
    }

    // Fire starting
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockIgnite(BlockIgniteEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        if (player != null && !canEdit(player, event.getBlock().getLocation(), "interact"))
            event.setCancelled(true);
    }

    // Spread into a protected area: fire, grass, mycelium, vines, and sculk
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockSpread(BlockSpreadEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                && isProtectedByFlag(event.getBlock().getLocation(), "block-place", true))
        {
            event.setCancelled(true);
        }
    }

    // Trees and other multi-block structures in the area
    @EventHandler(priority = EventPriority.NORMAL)
    public void onStructureGrow(StructureGrowEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
        {
            return;
        }

        final Player player = event.getPlayer();
        event.getBlocks().removeIf(state -> player == null
            ? isProtectedByFlag(state.getLocation(), "block-place", true)
            : !canEdit(player, state.getLocation(), "block-place"));
    }

    // Single-block growth: crops, sugar cane, cactus, bamboo
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockGrow(BlockGrowEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                && isProtectedByFlag(event.getBlock().getLocation(), "block-place", true))
        {
            event.setCancelled(true);
        }
    }

    // Blocks forming: snow layers, ice, concrete, frost walker trails, snow golem tracks
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockForm(BlockFormEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                && isProtectedByFlag(event.getBlock().getLocation(), "block-place", true))
        {
            event.setCancelled(true);
        }
    }

    // Blocks burning
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockBurn(BlockBurnEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                && isProtectedByFlag(event.getBlock().getLocation(), "block-place", true))
                    event.setCancelled(true);
    }

    // Water/lava flow
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockFromTo(BlockFromToEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean() 
                && !isProtectedByFlag(event.getBlock().getLocation(), "block-place", false)
                && isProtectedByFlag(event.getToBlock().getLocation(), "block-place", true))
                    event.setCancelled(true);
    }

    // Piston extend
    @EventHandler(priority = EventPriority.NORMAL)
    public void onPistonExtend(BlockPistonExtendEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        for (Block block : event.getBlocks())
        {
            if (isProtectedByFlag(block.getLocation(), "block-place", true))
            {
                event.setCancelled(true);
                return;
            }
        }
    }

    // Piston retract
    @EventHandler(priority = EventPriority.NORMAL)
    public void onPistonRetract(BlockPistonRetractEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        for (Block block : event.getBlocks())
            if (isProtectedByFlag(block.getLocation(), "block-break", true))
            {
                event.setCancelled(true);
                return;
            }
    }

    // Placing paintings, item frames, etc.
    @EventHandler(priority = EventPriority.NORMAL)
    public void onHangingPlace(HangingPlaceEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        if (player != null && canEdit(player, event.getEntity().getLocation(), "interact"))
            return;

        if (isProtectedByFlag(event.getEntity().getLocation(), "interact", true))
            event.setCancelled(true);
    }

    // Breaking paintings, item frames by entity
    @EventHandler(priority = EventPriority.NORMAL)
    public void onHangingBreak(HangingBreakByEntityEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        Entity remover = event.getRemover();
        if (remover instanceof Player player
                && canEdit(player, event.getEntity().getLocation(), "interact"))
            return;

        if (isProtectedByFlag(event.getEntity().getLocation(), "interact", true))
            event.setCancelled(true);
    }

    // Vehicle destruction (minecarts, boats)
    @EventHandler(priority = EventPriority.NORMAL)
    public void onVehicleDestroy(VehicleDestroyEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        Entity attacker = event.getAttacker();
        if (attacker instanceof Player player
                && canEdit(player, event.getVehicle().getLocation(), "interact"))
            return;

        if (isProtectedByFlag(event.getVehicle().getLocation(), "interact", true))
            event.setCancelled(true);
    }

    // Block fade (ice melting, snow melting, etc.) - protect structure integrity
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBlockFade(BlockFadeEvent event)
    {
        if (ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                && isProtectedByFlag(event.getBlock().getLocation(), "block-place", true))
                    event.setCancelled(true);
    }

    // Sign text editing (Minecraft 1.20+ allows editing signs after placement)
    @EventHandler(priority = EventPriority.NORMAL)
    public void onSignChange(SignChangeEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return;

        final Player player = event.getPlayer();
        if (!canEdit(player, event.getBlock().getLocation(), "interact"))
            event.setCancelled(true);
    }

    // Itemizer's /ii sign doesn't fire a SignChangeEvent
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onItemizerSignCommand(PlayerCommandPreprocessEvent event)
    {
        final String[] args = event.getMessage().substring(1).split(" +");
        if (args.length < 2 || !args[1].equalsIgnoreCase("sign"))
            return;

        final String label = args[0].toLowerCase(Locale.ROOT);
        if (!ITEMIZER_LABELS.contains(label))
            return;

        final Player player = event.getPlayer();
        final Block target = player.getTargetBlockExact(ITEMIZER_SIGN_REACH);
        if (target == null || !shouldBlockInteraction(player, target.getLocation()))
            return;

        event.setCancelled(true);
    }

    // Player interact (crop trampling, etc.)
    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerInteract(PlayerInteractEvent event)
    {
        final Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        if (block == null)
            return;

        final Location location = block.getLocation();
        if (!shouldBlockInteraction(player, location))
            return;

        if (event.getAction() == org.bukkit.event.block.Action.PHYSICAL)
        {
            event.setCancelled(true);
            return;
        }

        // block right-click interactions
		if ((event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) 
                && event.getItem() != null)
                    event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event)
    {
        final Player player = event.getPlayer();
        final Location location = event.getRightClicked().getLocation();
        
        if (shouldBlockInteraction(player, location))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean()
                || !(event.getEntity() instanceof Player))
            return;

        if (isProtectedByFlag(event.getEntity().getLocation(), "player-damage",
                ConfigEntry.PROTECTAREA_PROTECT_PLAYERS.getBoolean()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
                    return;

        for (LivingEntity affected : event.getAffectedEntities())
            if (affected instanceof Player
                    && isProtectedByFlag(affected.getLocation(), "block-potions",
                        ConfigEntry.PROTECTAREA_BLOCK_POTIONS.getBoolean()))
                event.setIntensity(affected, 0.0D);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLingeringPotionSplash(LingeringPotionSplashEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
                    return;

        if (isProtectedByFlag(event.getEntity().getLocation(), "block-potions",
                ConfigEntry.PROTECTAREA_BLOCK_POTIONS.getBoolean()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAreaEffectCloudApply(AreaEffectCloudApplyEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
                    return;

        event.getAffectedEntities()
             .removeIf(entity -> 
                       entity instanceof Player
                            && isProtectedByFlag(entity.getLocation(), "block-potions",
                                ConfigEntry.PROTECTAREA_BLOCK_POTIONS.getBoolean())
                    );
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onItemPickup(EntityPickupItemEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
                    return;

        if (event.getEntity() instanceof Player player
                && canEdit(player, event.getItem().getLocation(), "block-items"))
            return;

        if (isProtectedByFlag(event.getItem().getLocation(), "block-items",
                ConfigEntry.PROTECTAREA_BLOCK_ITEMS.getBoolean()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInventoryPickupItem(InventoryPickupItemEvent event)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
                    return;

        if (isProtectedByFlag(event.getItem().getLocation(), "block-items",
                ConfigEntry.PROTECTAREA_BLOCK_ITEMS.getBoolean()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event)
    {
        if (event instanceof PlayerTeleportEvent || !event.hasChangedPosition())
            return;
        handleTransition(event.getPlayer(), event.getFrom(), event.getTo());
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event)
    {
        if (!event.hasChangedPosition())
            return;
        handleTransition(event.getPlayer(), event.getFrom(), event.getTo());
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        final Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () ->
            handleTransition(player, null, player.getLocation()), 1L);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerRespawn(PlayerRespawnEvent event)
    {
        final Player player = event.getPlayer();
        final Location from = player.getLocation();
        final Location respawn = event.getRespawnLocation();
        Bukkit.getScheduler().runTaskLater(plugin, () ->
            handleTransition(player, from, respawn), 1L);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent event)
    {
        final Player player = event.getPlayer();
        if (plugin.ranks().isAdmin(player))
            return;
        if (isCommandBlocked(player.getLocation(), event.getMessage()))
        {
            event.setCancelled(true);
            plugin.messages().send(player, "<red>That command is blocked in this protected region.");
        }
    }

    private void attemptPacketEventsRegistration(final int attempt)
        {
            if (stopped || registeredPacketListener != null)
                return;

            final Plugin packetEvents = server.getPluginManager().getPlugin("packetevents");
            final Plugin packetEventsNamed = packetEvents != null
                ? packetEvents
                : server.getPluginManager().getPlugin("PacketEvents");
            if (packetEventsNamed != null && packetEventsNamed.isEnabled())
            {
                try
                {
                    registeredPacketListener = PacketEvents.getAPI().getEventManager()
                        .registerListener(new ProtectedAreaPacketListener());
                    FLog.info("[ProtectArea] Packet-level command and gamemode guard enabled.");
                }
                catch (RuntimeException | LinkageError ex)
                {
                    FLog.error("[ProtectArea] Could not register the PacketEvents listener", ex);
                    registeredPacketListener = null;
                    retryPacketEventsRegistration(attempt);
                }
                return;
            }

            if (attempt >= 15)
            {
                FLog.warn("[ProtectArea] PacketEvents is unavailable; command packets and F3+F4 gamemode changes cannot be region-blocked.");
                return;
            }
            retryPacketEventsRegistration(attempt);
        }

        private void retryPacketEventsRegistration(final int attempt)
        {
            if (attempt >= 15)
                return;
            packetEventsRetryTask = server.getScheduler().runTaskLater(plugin,
                () -> attemptPacketEventsRegistration(attempt + 1), 40L);
        }

        private final class ProtectedAreaPacketListener extends PacketListenerAbstract
        {
            private ProtectedAreaPacketListener()
            {
                super(PacketListenerPriority.HIGHEST);
            }

            @Override
            public void onPacketReceive(PacketReceiveEvent event)
            {
                final UUID uuid = event.getUser().getUUID();
                if (uuid == null)
                    return;
                final Player player = Bukkit.getPlayer(uuid);
                if (player == null || plugin.ranks().isAdmin(player))
                    return;

                if (event.getPacketType() == PacketType.Play.Client.CHANGE_GAME_MODE)
                {
                    final GameMode gameMode = new WrapperPlayClientChangeGameMode(event).getGameMode();
                    if (gameMode != null
                            && isCommandBlocked(player.getLocation(), "gamemode " + gameMode.name().toLowerCase(Locale.ROOT)))
                        event.setCancelled(true);
                    return;
                }

                final String command;
                if (event.getPacketType() == PacketType.Play.Client.CHAT_COMMAND)
                    command = new WrapperPlayClientChatCommand(event).getCommand();
                else if (event.getPacketType() == PacketType.Play.Client.CHAT_COMMAND_UNSIGNED)
                    command = new WrapperPlayClientChatCommandUnsigned(event).getCommand();
                else
                    return;

                if (command != null && isCommandBlocked(player.getLocation(), command))
                    event.setCancelled(true);
            }
        }

    private void handleTransition(final Player player, final Location from, final Location to)
    {
        if (player == null || !player.isOnline() || plugin.ranks().isAdmin(player))
            return;

        final List<ProtectedRegion> oldRegions = from == null
            ? List.of()
            : matchingRegions(from);
        final List<ProtectedRegion> newRegions = to == null
            ? List.of()
            : matchingRegions(to);

        newRegions.stream()
            .filter(region -> !oldRegions.contains(region))
            .forEach(region -> runCommands(player, region.getEntryCommands(), region, from, to));

        oldRegions.stream()
            .filter(region -> !newRegions.contains(region))
            .forEach(region -> runCommands(player, region.getExitCommands(), region, from, to));
    }

    private void runCommands(final Player player, final List<String> commands,
        final ProtectedRegion region, final Location from, final Location to)
    {
        commands.forEach(command ->
        {
            if (region.isCommandBlocked(command))
                return;
            final String substituted = substitute(command, player, region, from, to);
            String normalized = substituted.trim();
            if (normalized.startsWith("/"))
                normalized = normalized.substring(1);
            if (normalized.isEmpty())
                return;
            if (!Bukkit.dispatchCommand(player, normalized))
                FLog.warn("Protected region command failed for {}: {}", player.getName(), normalized);
        });
    }

    private String substitute(final String command, final Player player, final ProtectedRegion region,
        final Location from, final Location to)
    {
        final Location location = to != null ? to : from;
        final String world = location == null ? "" : location.getWorld().getName();
        final String fromWorld = from == null || from.getWorld() == null ? "" : from.getWorld().getName();
        final String toWorld = to == null || to.getWorld() == null ? "" : to.getWorld().getName();
        final double x = location == null ? 0.0 : location.getX();
        final double y = location == null ? 0.0 : location.getY();
        final double z = location == null ? 0.0 : location.getZ();

        return command
            .replace("<player>", player.getName())
            .replace("<player_uuid>", player.getUniqueId().toString())
            .replace("<region>", region.getName())
            .replace("<world>", world)
            .replace("<from_world>", fromWorld)
            .replace("<to_world>", toWorld)
            .replace("<x>", Double.toString(x))
            .replace("<y>", Double.toString(y))
            .replace("<z>", Double.toString(z));
    }

    private boolean shouldBlockInteraction(Player player, Location location)
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            return false;

        if (player != null && canEdit(player, location, "interact"))
            return false;

        return isInProtectedArea(location);
    }

    public boolean isInProtectedArea(final Location modifyLocation)
    {
        return areas
            .values()
            .stream()
            .anyMatch(area -> area.within(modifyLocation));
    }

    public boolean doesRegionOverlapWithProtectedArea(final Location min, final Location max, final World world)
    {
        return areas
            .values()
            .stream()
            .anyMatch(area -> area.within(min, max, world));
    }

    /**
     * Bounds of every protected area in {@code world}, one {minX, minY, minZ, maxX, maxY, maxZ} row per area.
     * The WorldEdit hook resolves this once per operation instead of checking the live area map for every
     * block it writes.
     */
    public int[][] getBoundsIn(final World world)
    {
        final UUID worldId = world.getUID();

        return areas.values()
                    .stream()
                    .filter(area -> area.isIn(worldId))
                    .map(ProtectedRegion::bounds)
                    .toArray(int[][]::new);
    }

    public ProtectedRegion addProtectedArea(final String name, final Location min, final Location max, final World world)
    {
        if (areas.values().stream().filter(area -> area.getName().equals(name)).count() != 0)
            return null;
        final UUID uuid = UUID.randomUUID();
        final ProtectedRegion region = new ProtectedRegion(uuid, name, min, max, world);
        areas.put(uuid, region);
        save();
        return region;
    }

    public ProtectedRegion updateProtectedRegion(final ProtectedRegion region, final Location min, final Location max, final World world)
    {
        region.setMinimumPoint(min);
        region.setMaximumPoint(max);
        region.setWorld(world);
        save();
        return region;
    }

    public ProtectedRegion getProtectedRegion(final String name)
    {
        for (final ProtectedRegion region : areas.values())
            if (region.getName().equals(name))
                return region;
        return null;
    }

    public boolean canEdit(final Player player, final Location location, final String action)
    {
        if (plugin.ranks().isAdmin(player))
            return true;

        final List<ProtectedRegion> matching = matchingRegions(location);
        if (matching.isEmpty())
            return true;

        final Optional<String> actionFlag = flagValue(matching, action);
        if (actionFlag.isPresent())
            return actionFlag.get().equals("allow");

        final Optional<String> buildFlag = flagValue(matching, "build");
        if (buildFlag.isPresent())
            return buildFlag.get().equals("allow");

        return matching.stream().allMatch(region -> region.isMember(player));
    }

    public boolean isProtectedByFlag(final Location location, final String flag, final boolean defaultProtected)
    {
        final List<ProtectedRegion> matching = matchingRegions(location);
        if (matching.isEmpty())
            return false;

        final Optional<String> value = flagValue(matching, flag);
        if (value.isPresent())
            return value.get().equals("deny");

        final Optional<String> build = flagValue(matching, "build");
        if (build.isPresent())
            return build.get().equals("deny");

        return defaultProtected;
    }

    public boolean isCommandBlocked(final Location location, final String command)
    {
        return matchingRegions(location)
            .stream()
            .anyMatch(region -> region.isCommandBlocked(command));
    }

    public List<ProtectedRegion> matchingRegions(final Location location)
    {
        return areas
            .values()
            .stream()
            .filter(region -> region.within(location))
            .toList();
    }

    private Optional<String> flagValue(final List<ProtectedRegion> matching, final String flag)
    {
        final String key = flag.toLowerCase(Locale.ROOT);
        final boolean denied = matching.stream()
            .anyMatch(region -> "deny".equals(region.getFlags().get(key)));
        if (denied)
            return Optional.of("deny");

        final boolean allowed = matching.stream()
            .anyMatch(region -> "allow".equals(region.getFlags().get(key)));
        if (allowed)
            return Optional.of("allow");

        return Optional.empty();
    }

    public List<String> getProtectedAreaNames()
    {
        return areas
            .values()
            .stream()
            .map(ProtectedRegion::getName)
            .sorted(String.CASE_INSENSITIVE_ORDER)
            .toList();
    }

    public void removeProtectedArea(final ProtectedRegion region)
    {
        areas.remove(region.getUuid());
        save();
    }

    public void clearProtectedAreas()
    {
        clearProtectedAreas(true);
    }

    public void clearProtectedAreas(boolean createSpawnpointProtectedAreas)
    {
        areas.clear();
        save();
    }

    private void sweepItems()
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean() || !ConfigEntry.PROTECTAREA_BLOCK_ITEMS.getBoolean())
            return;

        // Remove all items inside protected areas
        areas
            .values()
            .stream()
            .forEach(area -> {
                try
                {
                    area
                        .getWorld()
                        .getEntities()
                        .stream()
                        .filter(entity -> entity != null && entity instanceof Item && area.within(entity.getLocation()))
                        .forEach(Entity::remove);
                }
                catch (CantFindWorldException _) {}
            });
    }

    public static class ProtectedRegion
    {
        private UUID uuid;
        private String name;
        private Vector min;
        private Vector max;
        private UUID worldUUID;
        private transient World world;
        private Set<Subject> owners = new HashSet<>();
        private Set<Subject> members = new HashSet<>();
        private Map<String, String> flags = new HashMap<>();
        private List<String> entryCommands = new ArrayList<>();
        private List<String> exitCommands = new ArrayList<>();
        private List<String> blockedCommands = new ArrayList<>();

        public ProtectedRegion(final UUID uuid, final String name, final Location min, final Location max, final World world)
        {
            this.uuid = uuid;
            this.name = name;
            setMinimumPoint(min);
            setMaximumPoint(max);
            this.worldUUID = world.getUID();
        }

        public ProtectedRegion(final UUID uuid,
            final String name,
            final int minX,
            final int minY,
            final int minZ,
            final int maxX,
            final int maxY,
            final int maxZ,
            final String worldUUID) throws CantFindWorldException
        {
            this.uuid = uuid;
            this.name = name;
            try
            {
                // World is not deserialized directly here because
                // worlds are loaded dynamically. Save the UUID
                // and fetch the world from Bukkit later.
                this.worldUUID = UUID.fromString(worldUUID);
            }
            catch (IllegalArgumentException _)
            {
                throw new CantFindWorldException("Protected region has an invalid UUID for its world: " + worldUUID);
            }
            this.min = new Vector(minX, minY, minZ);
            this.max = new Vector(maxX, maxY, maxZ);
        }

        public record Subject(UUID uuid, String name)
        {
        }

        public UUID getUuid()
        {
            return uuid;
        }

        public String getName()
        {
            return name;
        }

        public Set<Subject> getOwners()
        {
            return owners == null ? Set.of() : Collections.unmodifiableSet(owners);
        }

        public Set<Subject> getMembers()
        {
            return members == null ? Set.of() : Collections.unmodifiableSet(members);
        }

        public void setOwners(final Set<Subject> owners)
        {
            this.owners = owners == null ? new HashSet<>() : new HashSet<>(owners);
        }

        public void setMembers(final Set<Subject> members)
        {
            this.members = members == null ? new HashSet<>() : new HashSet<>(members);
        }

        public boolean isOwner(final Player player)
        {
            return matchesSubject(owners, player);
        }

        public boolean isMember(final Player player)
        {
            return isOwner(player) || matchesSubject(members, player);
        }

        public void addOwner(final UUID uuid, final String name)
        {
            ensureSubjects();
            owners.removeIf(subject -> subject.uuid().equals(uuid));
            owners.add(new Subject(uuid, name));
        }

        public void removeOwner(final UUID uuid)
        {
            if (owners != null)
                owners.removeIf(subject -> subject.uuid().equals(uuid));
        }

        public void removeOwner(final UUID uuid, final String name)
        {
            if (owners != null)
                owners.removeIf(subject -> subject.uuid().equals(uuid)
                    || subject.name().equalsIgnoreCase(name));
        }

        public void addMember(final UUID uuid, final String name)
        {
            ensureSubjects();
            members.removeIf(subject -> subject.uuid().equals(uuid));
            members.add(new Subject(uuid, name));
        }

        public void removeMember(final UUID uuid)
        {
            if (members != null)
                members.removeIf(subject -> subject.uuid().equals(uuid));
        }

        public void removeMember(final UUID uuid, final String name)
        {
            if (members != null)
                members.removeIf(subject -> subject.uuid().equals(uuid)
                    || subject.name().equalsIgnoreCase(name));
        }

        public Map<String, String> getFlags()
        {
            return flags == null ? Map.of() : Collections.unmodifiableMap(flags);
        }

        public void setFlags(final Map<String, String> flags)
        {
            this.flags = flags == null ? new HashMap<>() : new HashMap<>(flags);
        }

        public void setFlag(final String key, final String value)
        {
            if (flags == null)
                flags = new HashMap<>();
            flags.put(key.toLowerCase(Locale.ROOT), value.toLowerCase(Locale.ROOT));
        }

        public void unsetFlag(final String key)
        {
            if (flags != null)
                flags.remove(key.toLowerCase(Locale.ROOT));
        }

        public List<String> getEntryCommands()
        {
            return entryCommands == null ? List.of() : Collections.unmodifiableList(entryCommands);
        }

        public void setEntryCommands(final List<String> commands)
        {
            entryCommands = commands == null ? new ArrayList<>() : new ArrayList<>(commands);
        }

        public List<String> getExitCommands()
        {
            return exitCommands == null ? List.of() : Collections.unmodifiableList(exitCommands);
        }

        public void setExitCommands(final List<String> commands)
        {
            exitCommands = commands == null ? new ArrayList<>() : new ArrayList<>(commands);
        }

        public void addEntryCommand(final String command)
        {
            if (entryCommands == null)
                entryCommands = new ArrayList<>();
            entryCommands.add(command);
        }

        public void removeEntryCommand(final int index)
        {
            if (entryCommands != null && index >= 0 && index < entryCommands.size())
                entryCommands.remove(index);
        }

        public void addExitCommand(final String command)
        {
            if (exitCommands == null)
                exitCommands = new ArrayList<>();
            exitCommands.add(command);
        }

        public void removeExitCommand(final int index)
        {
            if (exitCommands != null && index >= 0 && index < exitCommands.size())
                exitCommands.remove(index);
        }

        public List<String> getBlockedCommands()
        {
            return blockedCommands == null ? List.of() : Collections.unmodifiableList(blockedCommands);
        }

        public void setBlockedCommands(final List<String> commands)
        {
            blockedCommands = commands == null ? new ArrayList<>() : new ArrayList<>(commands);
        }

        public void addBlockedCommand(final String command)
        {
            if (blockedCommands == null)
                blockedCommands = new ArrayList<>();
            final String normalized = normalizeCommand(command);
            if (normalized != null
                    && blockedCommands.stream().noneMatch(value -> normalizeCommand(value).equalsIgnoreCase(normalized)))
                blockedCommands.add(normalized);
        }

        public void removeBlockedCommand(final String command)
        {
            final String normalized = normalizeCommand(command);
            if (blockedCommands != null && normalized != null)
                blockedCommands.removeIf(value ->
                    normalized.equalsIgnoreCase(normalizeCommand(value)));
        }

        public boolean isCommandBlocked(final String command)
        {
            final String normalized = normalizeCommand(command);
            if (normalized == null)
                return false;
            return blockedCommands != null
                && blockedCommands.stream().anyMatch(value ->
                {
                    final String blocked = normalizeCommand(value);
                    if (blocked == null)
                        return false;
                    if (blocked.equalsIgnoreCase(normalized))
                        return true;
                    final String blockedBase = commandBase(blocked);
                    return !blocked.contains(" ")
                        && blockedBase != null
                        && blockedBase.equalsIgnoreCase(commandBase(normalized));
                });
        }

        private void ensureSubjects()
        {
            if (owners == null)
                owners = new HashSet<>();
            if (members == null)
                members = new HashSet<>();
        }

        private static boolean matchesSubject(final Set<Subject> subjects, final Player player)
        {
            if (subjects == null)
                return false;
            return subjects.stream()
                .anyMatch(subject -> subject.uuid().equals(player.getUniqueId())
                    || subject.name().equalsIgnoreCase(player.getName()));
        }

        private static String commandBase(final String command)
        {
            if (command == null)
                return null;
            String normalized = command.trim();
            if (normalized.startsWith("/"))
                normalized = normalized.substring(1);
            final int separator = normalized.indexOf(' ');
            final String base = separator < 0 ? normalized : normalized.substring(0, separator);
            return base.isEmpty() ? null : base.toLowerCase(Locale.ROOT);
        }

        private static String normalizeCommand(final String command)
        {
            if (command == null)
                return null;
            String normalized = command.trim();
            if (normalized.startsWith("/"))
                normalized = normalized.substring(1).trim();
            normalized = normalized.replaceAll("\\s+", " ");
            return normalized.isEmpty() ? null : normalized.toLowerCase(Locale.ROOT);
        }

        /**
         * Raw world reference, usable for persistence without requiring the world to
         * currently be loaded in Bukkit (unlike {@link #getWorld()}).
         */
        public UUID getWorldUUID()
        {
            return worldUUID;
        }

        /**
         * Raw minimum corner, usable for persistence without requiring the world to
         * currently be loaded in Bukkit (unlike {@link #getMinimumPoint()}).
         */
        public Vector getMinVector()
        {
            return min;
        }

        /**
         * Raw maximum corner, usable for persistence without requiring the world to
         * currently be loaded in Bukkit (unlike {@link #getMaximumPoint()}).
         */
        public Vector getMaxVector()
        {
            return max;
        }

        public World getWorld() throws CantFindWorldException
        {
            if (this.world != null)
                return this.world;
            this.world = Bukkit.getWorld(worldUUID);
            if (this.world == null)
                throw new CantFindWorldException("Can't find world with UUID: " + worldUUID);
            return this.world;
        }

        public void setWorld(final World world)
        {
            this.worldUUID = world.getUID();
        }

        public Location getMinimumPoint() throws CantFindWorldException
        {
            return new Location(getWorld(), min.getBlockX(), min.getBlockY(), min.getBlockZ());
        }

        public Location getMaximumPoint() throws CantFindWorldException
        {
            return new Location(getWorld(), max.getBlockX(), max.getBlockY(), max.getBlockZ());
        }

        public void setMinimumPoint(final Location min)
        {
            this.min = new Vector(min.getBlockX(), min.getBlockY(), min.getBlockZ());
        }

        public void setMaximumPoint(final Location max)
        {
            this.max = new Vector(max.getBlockX(), max.getBlockY(), max.getBlockZ());
        }

        @Override
        public String toString()
        {
            final World world = Bukkit.getWorld(worldUUID);
            final String worldContent = world != null ? world.getName() : worldUUID.toString();

            return String.format("'%s' is a protected region in the '%s' world spanning from (%s, %s, %s) to (%s, %s, %s).",
                name,
                worldContent,
                min.getBlockX(),
                min.getBlockY(),
                min.getBlockZ(),
                max.getBlockX(),
                max.getBlockY(),
                max.getBlockZ());
        } 

        /**
         * Checks if a location is within the protected region.
         * 
         * @param loc the location to check
         * @return whether the location is in the protected region
         */
        public boolean within(final Location loc)
        {
            if (!worldUUID.equals(loc.getWorld().getUID()))
                return false;
            return loc.getY() <= max.getY() &&
                loc.getY() >= min.getY() &&
                loc.getX() <= max.getX() &&
                loc.getX() >= min.getX() &&
                loc.getZ() <= max.getZ() &&
                loc.getZ() >= min.getZ();
        }

        /**
         * Raw bounds as {minX, minY, minZ, maxX, maxY, maxZ}. Snapshotted for callers that test
         * many positions in a tight loop and must not touch the live region from another thread.
         */
        public int[] bounds()
        {
            return new int[]
            {
                min.getBlockX(), min.getBlockY(), min.getBlockZ(),
                max.getBlockX(), max.getBlockY(), max.getBlockZ()
            };
        }

        public boolean isIn(final UUID worldId)
        {
            return this.worldUUID.equals(worldId);
        }

        public boolean within(final Location min, final Location max, final World world)
        {
            if (!this.worldUUID.equals(world.getUID()))
                return false;

            // This logic is really hairy, but it's derived from here:
            // https://math.stackexchange.com/a/2651718

            return this.min.getBlockX() <= max.getBlockX()
                && min.getBlockX() <= this.max.getBlockX()
                && this.min.getBlockY() <= max.getBlockY()
                && min.getBlockY() <= this.max.getBlockY()
                && this.min.getBlockZ() <= max.getBlockZ()
                && min.getBlockZ() <= this.max.getBlockZ();
        }

        public static class CantFindWorldException extends Exception
        {
            private static final long serialVersionUID = 1L;

            public CantFindWorldException(String string)
            {
                super(string);
            }
        }
    }

    // Legacy class for reading old .dat files during migration
    private static class SerializableProtectedRegion implements Serializable
    {
        private static final long serialVersionUID = 213123517828282L;
        final double x, y, z;
        final double radius;
        final String worldName;
        final UUID worldUUID;

        private SerializableProtectedRegion()
        {
            this.x = 0;
            this.y = 0;
            this.z = 0;
            this.radius = 0;
            this.worldName = null;
            this.worldUUID = null;
        }
    }

}
