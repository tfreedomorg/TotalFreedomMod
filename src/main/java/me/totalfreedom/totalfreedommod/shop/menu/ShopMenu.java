package me.totalfreedom.totalfreedommod.shop.menu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import me.totalfreedom.totalfreedommod.shop.ShopItem;
import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.shop.items.PortalGun;

public final class ShopMenu implements ShopMenuHolder
{
    private static final int COLUMNS = 9;
    private static final int MAX_ITEMS_PER_ROW = 4;
    private static final int MIN_ROWS = 3;
    private static final int MAX_ROWS = 6;

    private final ShopManager shop;
    private final Inventory inventory;
    private final Map<Integer, ShopItem> itemsBySlot;

    public ShopMenu(ShopManager shop)
    {
        this.shop = shop;

        final List<ShopItem> items = shop.getItems();
        final int itemRows = Math.max(1, (items.size() + MAX_ITEMS_PER_ROW - 1) / MAX_ITEMS_PER_ROW);
        final int rows = Math.max(MIN_ROWS, itemRows + 2);
        if (rows > MAX_ROWS)
            throw new IllegalStateException("The shop contains more items than the menu can display.");

        this.inventory = Bukkit.createInventory(
                this,
                rows * COLUMNS,
                Component.text("Shop", NamedTextColor.GOLD));

        final Map<Integer, ShopItem> slots = new HashMap<>();
        for (int index = 0; index < items.size(); index++)
        {
            final int row = index / MAX_ITEMS_PER_ROW;
            final int columnInRow = index % MAX_ITEMS_PER_ROW;
            final int countInRow = Math.min(MAX_ITEMS_PER_ROW, items.size() - row * MAX_ITEMS_PER_ROW);
            final int rowWidth = countInRow * 2 - 1;
            final int firstColumn = (COLUMNS - rowWidth) / 2;
            final int column = firstColumn + columnInRow * 2;
            final int slot = (row + 1) * COLUMNS + column;
            slots.put(slot, items.get(index));
        }
        this.itemsBySlot = Map.copyOf(slots);
    }

    @Override
    public Inventory getInventory()
    {
        return inventory;
    }

    public Optional<ShopItem> itemAt(int slot)
    {
        return Optional.ofNullable(itemsBySlot.get(slot));
    }

    public void refresh(String username)
    {
        itemsBySlot.forEach((slot, item) -> inventory.setItem(slot, createDisplayItem(username, item)));
    }

    private ItemStack createDisplayItem(String username, ShopItem item)
    {
        final ItemStack displayItem = new ItemStack(item.icon());
        final ItemMeta meta = displayItem.getItemMeta();

        meta.displayName(Component.text(item.name(), NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        if (item.type() == ShopItem.Type.MENU)
        {
            final List<Component> lore = new ArrayList<>(descriptionLines(item));
            lore.addAll(List.of(
                    Component.empty().decoration(TextDecoration.ITALIC, false),
                    Component.text("COMMAND  ", NamedTextColor.DARK_GRAY)
                            .append(Component.text(item.abilityCommand(), NamedTextColor.AQUA))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty().decoration(TextDecoration.ITALIC, false),
                    Component.text("CLICK TO BROWSE", NamedTextColor.YELLOW)
                            .decoration(TextDecoration.ITALIC, false)));
            meta.lore(lore);
        }
        else if (item.id().equals(PortalGun.ITEM.id()))
        {
            final List<Component> lore = new ArrayList<>(descriptionLines(item));
            lore.addAll(List.of(
                    Component.empty().decoration(TextDecoration.ITALIC, false),
                    Component.text("BASE PRICE  ", NamedTextColor.DARK_GRAY)
                            .append(Component.text(item.price(), NamedTextColor.GOLD))
                            .append(Component.text(" coins", NamedTextColor.GRAY))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty().decoration(TextDecoration.ITALIC, false),
                    Component.text("CLICK TO BROWSE", NamedTextColor.YELLOW)
                            .decoration(TextDecoration.ITALIC, false)));
            meta.lore(lore);
        }
        else
        {
            final boolean owned = shop.hasPurchased(username, item.id());
            final String ownedAction = item.id().equals("discoarmour")
                    ? "UNLOCKED - CLICK TO APPLY"
                    : "UNLOCKED - CLICK TO GET ITEM";
            final List<Component> lore = new ArrayList<>(descriptionLines(item));
            lore.addAll(List.of(
                    Component.empty().decoration(TextDecoration.ITALIC, false),
                    Component.text("PRICE  ", NamedTextColor.DARK_GRAY)
                            .append(Component.text(item.price(), NamedTextColor.GOLD))
                            .append(Component.text(" coins", NamedTextColor.GRAY))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("COMMAND  ", NamedTextColor.DARK_GRAY)
                            .append(Component.text(item.abilityCommand(), NamedTextColor.AQUA))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty().decoration(TextDecoration.ITALIC, false),
                    Component.text(owned
                                    ? ownedAction
                                    : "CLICK TO PURCHASE",
                                    owned ? NamedTextColor.GREEN : NamedTextColor.YELLOW)
                            .decoration(TextDecoration.ITALIC, false)));
            final int cooldownSeconds = shop.cooldownSeconds(item.id());
            if (cooldownSeconds > 0)
            {
                lore.add(Component.text("COOLDOWN  ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(cooldownSeconds + " seconds", NamedTextColor.GRAY))
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        }

        displayItem.setItemMeta(meta);
        return displayItem;
    }

    private static List<Component> descriptionLines(ShopItem item)
    {
        return item.description().lines()
                .map(ShopMenu::descriptionLine)
                .toList();
    }

    private static Component descriptionLine(String line)
    {
        return Component.text(line, NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false);
    }
}
