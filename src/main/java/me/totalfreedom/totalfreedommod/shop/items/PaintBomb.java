package me.totalfreedom.totalfreedommod.shop.items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ThreadLocalRandom;
import java.util.UUID;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.ProtectArea;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.shop.ShopItem;
import me.totalfreedom.totalfreedommod.util.FTask;
import me.totalfreedom.totalfreedommod.util.JsonUtil;

public final class PaintBomb
{
    private static final List<Material> WOOL_COLORS = List.of(
            Material.WHITE_WOOL,
            Material.ORANGE_WOOL,
            Material.MAGENTA_WOOL,
            Material.LIGHT_BLUE_WOOL,
            Material.YELLOW_WOOL,
            Material.LIME_WOOL,
            Material.PINK_WOOL,
            Material.GRAY_WOOL,
            Material.LIGHT_GRAY_WOOL,
            Material.CYAN_WOOL,
            Material.PURPLE_WOOL,
            Material.BLUE_WOOL,
            Material.BROWN_WOOL,
            Material.GREEN_WOOL,
            Material.RED_WOOL,
            Material.BLACK_WOOL);
    private static final int RADIUS = 2;
    private static final long RESTORE_TICKS = 100L;
    private static final Type PAINTED_BLOCKS_TYPE = new TypeToken<List<StoredPaintedBlock>>() {}.getType();

    public static final ShopItem ITEM = new ShopItem(
            "paintbomb",
            "Paint Bomb",
            350,
            Material.EGG,
            "/paintbomb",
            "An egg that temporarily paints nearby blocks",
            ShopItem.Type.ABILITY);

    private final FreedomPlugin plugin;
    private final NamespacedKey projectileKey;
    private final Path paintedBlocksFile;
    private final Map<BlockKey, PaintedBlock> paintedBlocks = new HashMap<>();

    public PaintBomb(FreedomPlugin plugin)
    {
        this.plugin = plugin;
        this.projectileKey = new NamespacedKey(plugin, "shop_paint_bomb");
        this.paintedBlocksFile = plugin.getDataFolder().toPath().resolve("paintbomb-blocks.json");
    }

    private record BlockKey(UUID worldId, int x, int y, int z) {}

    private record PaintedBlock(Material original, String originalData, Material paint) {}

    private record StoredPaintedBlock(UUID worldId, int x, int y, int z, Material original,
                                      String originalData, Material paint) {}

    public void loadAndRestore() throws IOException
    {
        if (!Files.exists(paintedBlocksFile))
            return;

        final List<StoredPaintedBlock> stored;
        try (Reader reader = Files.newBufferedReader(paintedBlocksFile, StandardCharsets.UTF_8))
        {
            stored = JsonUtil.GSON.fromJson(reader, PAINTED_BLOCKS_TYPE);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse temporary Paint Bomb block data.", ex);
        }

        if (stored == null)
            throw new IOException("Temporary Paint Bomb block data is invalid.");

        final Map<BlockKey, PaintedBlock> loaded = new HashMap<>();
        for (StoredPaintedBlock entry : stored)
        {
            if (entry == null || entry.worldId() == null || entry.original() == null
                    || entry.originalData() == null || entry.paint() == null)
                throw new IOException("Temporary Paint Bomb block data contains an invalid entry.");

            try
            {
                Bukkit.createBlockData(entry.originalData());
            }
            catch (IllegalArgumentException ex)
            {
                throw new IOException("Temporary Paint Bomb block data contains invalid block data.", ex);
            }

            loaded.put(new BlockKey(entry.worldId(), entry.x(), entry.y(), entry.z()),
                    new PaintedBlock(entry.original(), entry.originalData(), entry.paint()));
        }

        paintedBlocks.putAll(loaded);
        restoreAll();
    }

    public boolean launch(Player player)
    {
        final Egg egg = player.launchProjectile(Egg.class);
        if (!egg.isValid())
            return false;

        egg.getPersistentDataContainer().set(projectileKey, PersistentDataType.BYTE, (byte) 1);
        return true;
    }

    public boolean isPaintBomb(Egg egg)
    {
        return egg.getPersistentDataContainer().has(projectileKey, PersistentDataType.BYTE);
    }

    public void impact(Egg egg) throws IOException
    {
        final Player shooter = egg.getShooter() instanceof Player player ? player : null;
        if (shooter == null)
            return;

        final Location impact = egg.getLocation();
        final World world = impact.getWorld();
        final int centerX = impact.getBlockX();
        final int centerY = impact.getBlockY();
        final int centerZ = impact.getBlockZ();
        final Map<BlockKey, PaintedBlock> newPaints = new HashMap<>();
        final ProtectArea protectArea = plugin.services().require(ProtectArea.class);
        final boolean protectAreasEnabled = ConfigEntry.PROTECTAREA_ENABLED.getBoolean();
        final boolean canEditProtectedAreas = plugin.ranks().isAdmin(shooter);

        for (int x = -RADIUS; x <= RADIUS; x++)
        {
            for (int y = -RADIUS; y <= RADIUS; y++)
            {
                for (int z = -RADIUS; z <= RADIUS; z++)
                {
                    if (x * x + y * y + z * z > RADIUS * RADIUS)
                        continue;

                    final Block block = world.getBlockAt(centerX + x, centerY + y, centerZ + z);
                    final Location blockLocation = block.getLocation();
                    final BlockKey key = key(block);
                    if (paintedBlocks.containsKey(key)
                            || !isPaintable(block)
                            || (protectAreasEnabled && !canEditProtectedAreas
                            && protectArea.isInProtectedArea(blockLocation)))
                        continue;

                    final Material paint = WOOL_COLORS.get(ThreadLocalRandom.current().nextInt(WOOL_COLORS.size()));
                    newPaints.put(key, new PaintedBlock(block.getType(), block.getBlockData().getAsString(), paint));
                }
            }
        }

        if (newPaints.isEmpty())
            return;

        paintedBlocks.putAll(newPaints);
        try
        {
            savePaintedBlocks();
        }
        catch (IOException ex)
        {
            newPaints.keySet().forEach(paintedBlocks::remove);
            throw ex;
        }

        newPaints.forEach((key, painted) ->
        {
            final Block block = world.getBlockAt(key.x(), key.y(), key.z());
            block.setType(painted.paint(), false);
        });

        plugin.getServer().getScheduler().runTaskLater(plugin, FTask.guard(
                "Shop/PaintBomb/restore", () -> newPaints.keySet().forEach(this::restore)), RESTORE_TICKS);
    }

    public void restoreAll()
    {
        final List<BlockKey> restored = new ArrayList<>();
        paintedBlocks.forEach((key, painted) ->
        {
            final World world = Bukkit.getWorld(key.worldId());
            if (world == null)
                return;

            restoreBlock(world.getBlockAt(key.x(), key.y(), key.z()), painted);
            restored.add(key);
        });

        restored.forEach(paintedBlocks::remove);
        if (!restored.isEmpty())
        {
            try
            {
                savePaintedBlocks();
            }
            catch (IOException ex)
            {
                plugin.getLogger().severe("Could not save restored Paint Bomb block data: " + ex.getMessage());
            }
        }
    }

    public boolean isProtected(Block block)
    {
        return paintedBlocks.containsKey(key(block));
    }

    private void restore(BlockKey key)
    {
        final PaintedBlock painted = paintedBlocks.get(key);
        if (painted == null)
            return;

        final World world = Bukkit.getWorld(key.worldId());
        if (world == null)
            return;

        restoreBlock(world.getBlockAt(key.x(), key.y(), key.z()), painted);
        paintedBlocks.remove(key);
        try
        {
            savePaintedBlocks();
        }
        catch (IOException ex)
        {
            plugin.getLogger().severe("Could not save restored Paint Bomb block data: " + ex.getMessage());
        }
    }

    private static void restoreBlock(Block block, PaintedBlock painted)
    {
        if (block.getType() == painted.paint())
        {
            block.setType(painted.original(), false);
            block.setBlockData(Bukkit.createBlockData(painted.originalData()), false);
        }
    }

    private static BlockKey key(Block block)
    {
        return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    private void savePaintedBlocks() throws IOException
    {
        if (paintedBlocks.isEmpty())
        {
            Files.deleteIfExists(paintedBlocksFile);
            return;
        }

        final Path directory = paintedBlocksFile.getParent();
        Files.createDirectories(directory);
        final Path temporary = Files.createTempFile(directory, "paintbomb-", ".tmp");
        try
        {
            final List<StoredPaintedBlock> stored = paintedBlocks.entrySet().stream()
                    .map(entry -> new StoredPaintedBlock(entry.getKey().worldId(), entry.getKey().x(),
                            entry.getKey().y(), entry.getKey().z(), entry.getValue().original(),
                            entry.getValue().originalData(), entry.getValue().paint()))
                    .toList();
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))
            {
                JsonUtil.GSON.toJson(stored, PAINTED_BLOCKS_TYPE, writer);
            }

            try
            {
                Files.move(temporary, paintedBlocksFile, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException ex)
            {
                Files.move(temporary, paintedBlocksFile, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        finally
        {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean isPaintable(Block block)
    {
        final Material type = block.getType();
        return type.isSolid()
                && !type.hasGravity()
                && !(block.getState() instanceof TileState)
                && !(block.getBlockData() instanceof Openable)
                && !(block.getBlockData() instanceof Powerable);
    }
}
