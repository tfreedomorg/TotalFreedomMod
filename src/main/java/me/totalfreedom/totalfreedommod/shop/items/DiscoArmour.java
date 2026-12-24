package me.totalfreedom.totalfreedommod.shop.items;

import java.util.List;
import java.util.stream.IntStream;

import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.shop.ShopItem;

public final class DiscoArmour
{
    private static final List<Color> COLORS = List.of(
            Color.fromRGB(255, 0, 0),
            Color.fromRGB(255, 96, 0),
            Color.fromRGB(255, 192, 0),
            Color.fromRGB(192, 255, 0),
            Color.fromRGB(64, 255, 0),
            Color.fromRGB(0, 255, 64),
            Color.fromRGB(0, 255, 160),
            Color.fromRGB(0, 224, 255),
            Color.fromRGB(0, 128, 255),
            Color.fromRGB(32, 32, 255),
            Color.fromRGB(128, 0, 255),
            Color.fromRGB(224, 0, 255),
            Color.fromRGB(255, 0, 192),
            Color.fromRGB(255, 0, 96),
            Color.fromRGB(255, 64, 64),
            Color.fromRGB(255, 160, 96));

    public static final ShopItem ITEM = new ShopItem(
            "discoarmour",
            "Disco Armour",
            1200,
            Material.LEATHER_CHESTPLATE,
            "/discoarmour",
            "A colour-cycling leather armour set",
            ShopItem.Type.ABILITY);

    private DiscoArmour()
    {
    }

    public static NamespacedKey key(FreedomPlugin plugin)
    {
        return new NamespacedKey(plugin, "disco_armour");
    }

    public static boolean apply(Player player, NamespacedKey discoArmourKey, int colorIndex)
    {
        final ItemStack[] existingArmour = player.getInventory().getArmorContents();
        if (IntStream.range(0, existingArmour.length)
                .anyMatch(index -> existingArmour[index] != null && !existingArmour[index].getType().isAir()))
            return false;

        player.getInventory().setArmorContents(new ItemStack[]
        {
                createPiece(Material.LEATHER_BOOTS, "Disco Boots", discoArmourKey, colorIndex),
                createPiece(Material.LEATHER_LEGGINGS, "Disco Leggings", discoArmourKey, colorIndex + 4),
                createPiece(Material.LEATHER_CHESTPLATE, "Disco Chestplate", discoArmourKey, colorIndex + 8),
                createPiece(Material.LEATHER_HELMET, "Disco Helmet", discoArmourKey, colorIndex + 12)
        });
        return true;
    }

    public static void cycle(Player player, NamespacedKey discoArmourKey, int colorIndex)
    {
        final ItemStack[] armour = player.getInventory().getArmorContents();
        boolean changed = false;
        for (int slot = 0; slot < armour.length; slot++)
        {
            final ItemStack item = armour[slot];
            if (item == null || !(item.getItemMeta() instanceof LeatherArmorMeta meta)
                    || !meta.getPersistentDataContainer().has(discoArmourKey, PersistentDataType.BYTE))
                continue;

            meta.setColor(COLORS.get(Math.floorMod(colorIndex + slot * 4, COLORS.size())));
            item.setItemMeta(meta);
            changed = true;
        }

        if (changed)
            player.getInventory().setArmorContents(armour);
    }

    private static ItemStack createPiece(
            Material material, String name, NamespacedKey discoArmourKey, int colorIndex)
    {
        final ItemStack item = new ItemStack(material);
        final ItemMeta itemMeta = item.getItemMeta();
        final LeatherArmorMeta meta = (LeatherArmorMeta) itemMeta;
        meta.displayName(Component.text(name, NamedTextColor.LIGHT_PURPLE)
                .decoration(TextDecoration.ITALIC, false));
        meta.setColor(COLORS.get(Math.floorMod(colorIndex, COLORS.size())));
        meta.getPersistentDataContainer().set(discoArmourKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }
}
