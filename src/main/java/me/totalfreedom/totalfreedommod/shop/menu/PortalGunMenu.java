package me.totalfreedom.totalfreedommod.shop.menu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.shop.items.PortalGun;
import me.totalfreedom.totalfreedommod.shop.items.PortalGunColorTheme;

public final class PortalGunMenu implements ShopMenuHolder
{
    private static final int MENU_SIZE = 45;
    private static final int PORTAL_GUN_SLOT = 13;
    private static final int[] COLOR_SLOTS = {28, 29, 30, 31, 32, 33, 34};

    private final ShopManager shop;
    private final Inventory inventory;
    private final Map<Integer, PortalGunColorTheme> themesBySlot = new HashMap<>();

    public PortalGunMenu(ShopManager shop)
    {
        this.shop = shop;
        this.inventory = Bukkit.createInventory(
                this,
                MENU_SIZE,
                Component.text("Portal Gun", NamedTextColor.BLUE));

        for (int index = 0; index < COLOR_SLOTS.length; index++)
            themesBySlot.put(COLOR_SLOTS[index], PortalGunColorTheme.availableThemes().get(index));
    }

    @Override
    public Inventory getInventory()
    {
        return inventory;
    }

    public boolean isPortalGunSlot(int slot)
    {
        return slot == PORTAL_GUN_SLOT;
    }

    public Optional<PortalGunColorTheme> themeAt(int slot)
    {
        return Optional.ofNullable(themesBySlot.get(slot));
    }

    public void refresh(Player player)
    {
        inventory.setItem(PORTAL_GUN_SLOT, createPortalGunItem(player));
        themesBySlot.forEach((slot, theme) -> inventory.setItem(slot, createThemeItem(player, theme)));
    }

    private ItemStack createPortalGunItem(Player player)
    {
        final ItemStack itemStack = new ItemStack(PortalGun.ITEM.icon());
        final ItemMeta meta = itemStack.getItemMeta();
        final boolean owned = shop.hasPurchased(player.getName(), PortalGun.ITEM.id());
        meta.displayName(Component.text(PortalGun.ITEM.name(), NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));

        final List<Component> lore = PortalGun.ITEM.description().lines()
                .map(line -> Component.text(line, NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false))
                .collect(Collectors.toCollection(ArrayList::new));
        lore.add(Component.empty().decoration(TextDecoration.ITALIC, false));
        if (owned)
        {
            lore.add(Component.text("UNLOCKED - CLICK TO GET ITEM", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
        }
        else
        {
            lore.add(Component.text("PRICE  ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(PortalGun.ITEM.price(), NamedTextColor.GOLD))
                    .append(Component.text(" coins", NamedTextColor.GRAY))
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("CLICK TO PURCHASE", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
        }

        meta.lore(lore);
        itemStack.setItemMeta(meta);
        return itemStack;
    }

    private ItemStack createThemeItem(Player player, PortalGunColorTheme theme)
    {
        final ItemStack itemStack = new ItemStack(Material.DIAMOND_HORSE_ARMOR);
        final ItemMeta meta = itemStack.getItemMeta();
        final boolean ownsPortalGun = shop.hasPurchased(player.getName(), PortalGun.ITEM.id());
        final boolean owned = !theme.isPurchasable()
                || shop.hasPurchased(player.getName(), theme.purchaseId());
        final boolean selected = shop.getSelectedPortalGunColor(player.getName()) == theme;
        final Component displayName = Component.text(theme.firstName(), TextColor.color(theme.firstColorRgb()))
                .append(Component.text(" + ", NamedTextColor.GRAY))
                .append(Component.text(theme.secondName(), TextColor.color(theme.secondColorRgb())))
                .decoration(TextDecoration.ITALIC, false);
        meta.displayName(displayName);

        final List<Component> lore = new ArrayList<>();
        if (theme.isPurchasable() && !owned)
            lore.add(Component.text(PortalGunColorTheme.PRICE, NamedTextColor.GOLD)
                    .append(Component.text(" coins", NamedTextColor.GRAY))
                    .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text(
                        !ownsPortalGun
                                ? "BUY THE PORTAL GUN FIRST"
                                : selected ? "SELECTED" : owned ? "CLICK TO EQUIP" : "CLICK TO PURCHASE",
                        !ownsPortalGun
                                ? NamedTextColor.RED
                                : selected ? NamedTextColor.GREEN : owned ? NamedTextColor.AQUA : NamedTextColor.YELLOW)
                .decoration(TextDecoration.ITALIC, false));

        meta.lore(lore);
        itemStack.setItemMeta(meta);
        return itemStack;
    }
}
