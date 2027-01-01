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

import me.totalfreedom.totalfreedommod.shop.ParticleEffectService;
import me.totalfreedom.totalfreedommod.shop.ParticleEffectService.ParticleEffect;

public final class ParticleEffectMenu implements ShopMenuHolder
{
    private static final int MENU_SIZE = 54;
    private static final int CLEAR_SLOT = 49;
    private static final int[] SLOTS = {10, 12, 14, 16, 19, 21, 23, 25, 28, 30, 32, 34, 37, 39, 41, 43};

    private final ParticleEffectService service;
    private final Inventory inventory;
    private final Map<Integer, ParticleEffect> effectsBySlot;

    public ParticleEffectMenu(ParticleEffectService service)
    {
        this.service = service;
        this.inventory = Bukkit.createInventory(this, MENU_SIZE,
                Component.text("Particle Effects", NamedTextColor.LIGHT_PURPLE));
        final Map<Integer, ParticleEffect> slots = new HashMap<>();
        for (ParticleEffect effect : ParticleEffect.values())
            slots.put(SLOTS[effect.slot()], effect);
        effectsBySlot = Map.copyOf(slots);
    }

    @Override
    public Inventory getInventory()
    {
        return inventory;
    }

    public Optional<ParticleEffect> effectAt(int slot)
    {
        return Optional.ofNullable(effectsBySlot.get(slot));
    }

    public boolean isClearSlot(int slot)
    {
        return slot == CLEAR_SLOT;
    }

    public void refresh(Player player)
    {
        effectsBySlot.forEach((slot, effect) -> inventory.setItem(slot, createEffectItem(player, effect)));
        inventory.setItem(CLEAR_SLOT, createClearItem());
    }

    private ItemStack createEffectItem(Player player, ParticleEffect effect)
    {
        final ItemStack itemStack = new ItemStack(effect.icon());
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(Component.text(effect.displayName(), NamedTextColor.LIGHT_PURPLE)
                .decoration(TextDecoration.ITALIC, false));
        final boolean owned = service.hasPurchased(player, effect);
        final boolean selected = service.selected(player.getName()).orElse(null) == effect;
        final Component price = Component.text("PRICE  ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(effect.price(), NamedTextColor.GOLD))
                        .append(Component.text(" coins", NamedTextColor.GRAY));
        final Component action = Component.text(selected
                        ? "SELECTED"
                        : owned ? "CLICK TO SELECT" : effect.price() == 0 ? "CLICK TO GET" : "CLICK TO PURCHASE",
                selected ? NamedTextColor.GREEN : owned ? NamedTextColor.AQUA : NamedTextColor.YELLOW)
                .decoration(TextDecoration.ITALIC, false);
        meta.lore(effect.price() == 0
                ? List.of(action)
                : List.of(price.decoration(TextDecoration.ITALIC, false), action));
        itemStack.setItemMeta(meta);
        return itemStack;
    }

    private static ItemStack createClearItem()
    {
        final ItemStack itemStack = new ItemStack(Material.BARRIER);
        final ItemMeta meta = itemStack.getItemMeta();
        meta.displayName(Component.text("Clear Particle Effect", NamedTextColor.RED)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("Stop showing your particle effect.", NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)));
        itemStack.setItemMeta(meta);
        return itemStack;
    }
}
