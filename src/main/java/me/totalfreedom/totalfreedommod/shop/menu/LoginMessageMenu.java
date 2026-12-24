package me.totalfreedom.totalfreedommod.shop.menu;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.shop.loginmessages.LoginMessagePreset;
import me.totalfreedom.totalfreedommod.shop.loginmessages.LoginMessagePresets;

public final class LoginMessageMenu implements ShopMenuHolder
{
    private static final int COLUMNS = 9;
    private static final int CLEAR_SLOT = 49;
    private static final int MENU_SIZE = 54;
    private static final int PRESET_ROWS = 3;

    private final ShopManager shop;
    private final Inventory inventory;
    private final Map<Integer, LoginMessagePreset> presetsBySlot;

    public LoginMessageMenu(ShopManager shop)
    {
        this.shop = shop;
        this.inventory = Bukkit.createInventory(
                this,
                MENU_SIZE,
                Component.text("Login Messages", NamedTextColor.DARK_GREEN));

        final Map<Integer, LoginMessagePreset> slots = new HashMap<>();
        int presetIndex = 0;
        for (int row = 0; row < PRESET_ROWS; row++)
        {
            final int remaining = LoginMessagePresets.ALL.size() - presetIndex;
            final int rowsLeft = PRESET_ROWS - row;
            final int countInRow = (remaining + rowsLeft - 1) / rowsLeft;
            final int firstColumn = (COLUMNS - countInRow) / 2;
            for (int column = 0; column < countInRow; column++)
            {
                final int slot = (row + 1) * COLUMNS + firstColumn + column;
                slots.put(slot, LoginMessagePresets.ALL.get(presetIndex++));
            }
        }
        this.presetsBySlot = Map.copyOf(slots);
    }

    @Override
    public Inventory getInventory()
    {
        return inventory;
    }

    public Optional<LoginMessagePreset> presetAt(int slot)
    {
        return Optional.ofNullable(presetsBySlot.get(slot));
    }

    public boolean isClearSlot(int slot)
    {
        return slot == CLEAR_SLOT;
    }

    public void refresh(Player player)
    {
        presetsBySlot.forEach((slot, preset) -> inventory.setItem(slot, createPresetItem(player, preset)));
        inventory.setItem(4, createStaffNoticeItem());
        inventory.setItem(CLEAR_SLOT, createClearItem());
    }

    private static ItemStack createStaffNoticeItem()
    {
        final ItemStack itemStack = new ItemStack(Material.BOOK);
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(Component.text("Staff Login Note", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("If you are staff, your custom staff login overrides this preset.",
                        NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        itemStack.setItemMeta(meta);
        return itemStack;
    }

    private ItemStack createPresetItem(Player player, LoginMessagePreset preset)
    {
        final ItemStack itemStack = new ItemStack(Material.NAME_TAG);
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(shop.previewLoginMessage(player, preset).decoration(TextDecoration.ITALIC, false));

        final boolean owned = shop.hasPurchasedLoginMessage(player.getName(), preset);
        final boolean selected = shop.isLoginMessageSelected(player, preset);
        meta.lore(List.of(
                Component.empty().decoration(TextDecoration.ITALIC, false),
                Component.text("PRICE  ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(preset.price(), NamedTextColor.GOLD))
                        .append(Component.text(" coins", NamedTextColor.GRAY))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text(selected
                                ? "SELECTED"
                                : owned ? "CLICK TO SELECT" : "CLICK TO PURCHASE",
                        selected ? NamedTextColor.GREEN : owned ? NamedTextColor.AQUA : NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false)));

        itemStack.setItemMeta(meta);
        return itemStack;
    }

    private static ItemStack createClearItem()
    {
        final ItemStack itemStack = new ItemStack(Material.BARRIER);
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(Component.text("Clear Login Message", NamedTextColor.RED)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Use your default login message again.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        itemStack.setItemMeta(meta);
        return itemStack;
    }
}
