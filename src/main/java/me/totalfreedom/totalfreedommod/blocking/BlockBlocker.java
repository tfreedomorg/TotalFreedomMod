package me.totalfreedom.totalfreedommod.blocking;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.inventory.ItemStack;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.TotalFreedomMod;
import me.totalfreedom.totalfreedommod.blocking.sign.SignBlocks;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.util.FLog;
import me.totalfreedom.totalfreedommod.util.FUtil;

public class BlockBlocker extends FreedomService
{

    private final Set<Material> disabledBlocks = new HashSet<>();

    public BlockBlocker(TotalFreedomMod plugin)
    {
        super(plugin);
    }

    @Override
    protected void onStart()
    {
        loadBlocks(ConfigEntry.BLOCK_BLOCKER_DISABLED_BLOCKS.getStringList());
    }

    @Override
    protected void onStop()
    {
        disabledBlocks.clear();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event)
    {
        final Player player = event.getPlayer();

        if (ConfigEntry.BLOCK_BLOCKER_ENABLED.getBoolean() && disabledBlocks.contains(event.getBlockPlaced().getType()))
        {
            MessageUtils.send(player, "<gray>Placement of this block is currently disabled.");
            event.setCancelled(true);
            return;
        }

        if (SignBlocks.isSignBlock(event.getBlockPlaced()))
        {
            if (signPlacementBlocked())
            {
                player.getInventory().setItem(player.getInventory().getHeldItemSlot(), new ItemStack(Material.COOKIE, 1));
                player.sendMessage(Component.text("Sign placement is currently disabled.", NamedTextColor.GRAY));

                event.setCancelled(true);
            }
            return;
        }

        switch (event.getBlockPlaced().getType())
        {
            case LAVA:
            {
                if (ConfigEntry.ALLOW_LAVA_PLACE.getBoolean())
                {
                    FLog.info(String.format("%s placed lava @ %s", player.getName(), FUtil.formatLocation(event.getBlock().getLocation())));

                    player.getInventory().clear(player.getInventory().getHeldItemSlot());
                }
                else
                {
                    player.getInventory().setItem(player.getInventory().getHeldItemSlot(), new ItemStack(Material.COOKIE, 1));
                    player.sendMessage(Component.text("Lava placement is currently disabled.", NamedTextColor.GRAY));

                    event.setCancelled(true);
                }
                break;
            }
            case WATER:
            {
                if (ConfigEntry.ALLOW_WATER_PLACE.getBoolean())
                {
                    FLog.info(String.format("%s placed water @ %s", player.getName(), FUtil.formatLocation(event.getBlock().getLocation())));

                    player.getInventory().clear(player.getInventory().getHeldItemSlot());
                }
                else
                {
                    player.getInventory().setItem(player.getInventory().getHeldItemSlot(), new ItemStack(Material.COOKIE, 1));
                    player.sendMessage(Component.text("Water placement is currently disabled.", NamedTextColor.GRAY));

                    event.setCancelled(true);
                }
                break;
            }
            case FIRE:
            {
                if (ConfigEntry.ALLOW_FIRE_PLACE.getBoolean())
                {
                    FLog.info(String.format("%s placed fire @ %s", player.getName(), FUtil.formatLocation(event.getBlock().getLocation())));

                    player.getInventory().clear(player.getInventory().getHeldItemSlot());
                }
                else
                {
                    player.getInventory().setItem(player.getInventory().getHeldItemSlot(), new ItemStack(Material.COOKIE, 1));
                    player.sendMessage(Component.text("Fire placement is currently disabled.", NamedTextColor.GRAY));

                    event.setCancelled(true);
                }
                break;
            }
            case TNT:
            {
                if (ConfigEntry.ALLOW_EXPLOSIONS.getBoolean())
                {
                    FLog.info(String.format("%s placed TNT @ %s", player.getName(), FUtil.formatLocation(event.getBlock().getLocation())));

                    player.getInventory().clear(player.getInventory().getHeldItemSlot());
                }
                else
                {
                    player.getInventory().setItem(player.getInventory().getHeldItemSlot(), new ItemStack(Material.COOKIE, 1));

                    player.sendMessage(Component.text("TNT is currently disabled.", NamedTextColor.GRAY));
                    event.setCancelled(true);
                }
                break;
            }
            case SPAWNER:
            {
                if (plugin.gs.blocking(event.getBlock().getWorld().getName()).spawnerPlace())
                {
                    player.sendMessage(Component.text("Spawners are currently disabled.", NamedTextColor.GRAY));

                    event.setCancelled(true);
                }
                break;
            }
            case STRUCTURE_BLOCK:
            case STRUCTURE_VOID:
            {
                player.sendMessage(Component.text("Structure blocks are disabled.", NamedTextColor.GRAY));

                event.setCancelled(true);
                break;
            }
            default: break;
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntitySpawn(EntitySpawnEvent event)
    {
        if (!(event.getEntity() instanceof FallingBlock falling))
        {
            return;
        }

        if (fallingBlocksBlocked())
        {
            event.setCancelled(true);
            return;
        }

        if (fallingSignsBlocked() && SignBlocks.isSignMaterial(falling.getBlockData().getMaterial()))
        {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event)
    {
        if (!(event.getEntity() instanceof FallingBlock))
        {
            return;
        }

        if (fallingBlocksBlocked())
        {
            event.setCancelled(true);
            event.getEntity().remove();
            return;
        }

        if (fallingSignsBlocked() && SignBlocks.isSignBlock(event.getBlock()))
        {
            event.setCancelled(true);
            event.getEntity().remove();
        }
    }

    public void blockBlockType(Material type)
    {
        if (disabledBlocks.add(type))
        {
            saveDisabledBlocks();
        }
    }

    public void removeBlockedBlockType(Material type)
    {
        if (disabledBlocks.remove(type))
        {
            saveDisabledBlocks();
        }
    }

    public void clearBlockedBlockTypes()
    {
        if (!disabledBlocks.isEmpty())
        {
            disabledBlocks.clear();
            saveDisabledBlocks();
        }
    }

    public boolean isBlockTypeBlocked(Material type)
    {
        return disabledBlocks.contains(type);
    }

    public List<Material> getBlockedBlockTypes()
    {
        return disabledBlocks.stream()
                .sorted((first, second) -> first.key().compareTo(second.key()))
                .toList();
    }

    private void loadBlocks(List<String> configuredBlocks)
    {
        configuredBlocks.forEach(value ->
        {
            if (!Key.parseable(value))
            {
                FLog.warning("[BlockBlocker] Ignoring invalid blocked block type key: " + value);
                return;
            }

            final Material material = Registry.MATERIAL.get(Key.key(value));
            if (material == null || !material.isBlock())
            {
                FLog.warning("[BlockBlocker] Ignoring unknown or non-block material: " + value);
                return;
            }

            disabledBlocks.add(material);
        });
    }

    private void saveDisabledBlocks()
    {
        ConfigEntry.BLOCK_BLOCKER_DISABLED_BLOCKS.setList(getBlockedBlockTypes().stream()
                .map(material -> material.key().asString())
                .toList());
        plugin.config.save();
    }

    private boolean signPlacementBlocked()
    {
        return Boolean.FALSE.equals(ConfigEntry.ALLOW_SIGN_PLACE.getBoolean());
    }

    private boolean fallingSignsBlocked()
    {
        return Boolean.FALSE.equals(ConfigEntry.ALLOW_FALLING_SIGNS.getBoolean());
    }

    private boolean fallingBlocksBlocked()
    {
        return Boolean.FALSE.equals(ConfigEntry.ALLOW_FALLING_BLOCKS.getBoolean());
    }

}
