package me.totalfreedom.totalfreedommod.shop.items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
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
    private final Map<Location, PaintedBlock> paintedBlocks = new HashMap<>();

    public PaintBomb(FreedomPlugin plugin)
    {
        this.plugin = plugin;
        this.projectileKey = new NamespacedKey(plugin, "shop_paint_bomb");
    }

    private record PaintedBlock(BlockState original, Material paint) {}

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

    public void impact(Egg egg)
    {
        final Player shooter = egg.getShooter() instanceof Player player ? player : null;
        if (shooter == null)
            return;

        final Location impact = egg.getLocation();
        final World world = impact.getWorld();
        final int centerX = impact.getBlockX();
        final int centerY = impact.getBlockY();
        final int centerZ = impact.getBlockZ();
        final List<Location> affectedBlocks = new ArrayList<>();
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
                    if (paintedBlocks.containsKey(blockLocation)
                            || !isPaintable(block)
                            || (protectAreasEnabled && !canEditProtectedAreas
                            && protectArea.isInProtectedArea(blockLocation)))
                        continue;

                    final Material paint = WOOL_COLORS.get(ThreadLocalRandom.current().nextInt(WOOL_COLORS.size()));
                    paintedBlocks.put(blockLocation, new PaintedBlock(block.getState(), paint));
                    block.setType(paint, false);
                    affectedBlocks.add(blockLocation);
                }
            }
        }

        plugin.getServer().getScheduler().runTaskLater(plugin, FTask.guard(
                "Shop/PaintBomb/restore", () -> affectedBlocks.forEach(this::restore)), RESTORE_TICKS);
    }

    public void restoreAll()
    {
        List.copyOf(paintedBlocks.keySet()).forEach(this::restore);
    }

    private void restore(Location blockLocation)
    {
        final PaintedBlock painted = paintedBlocks.remove(blockLocation);
        if (painted == null)
            return;

        final Block block = painted.original().getBlock();
        if (block.getType() == painted.paint())
            painted.original().update(true, false);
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
