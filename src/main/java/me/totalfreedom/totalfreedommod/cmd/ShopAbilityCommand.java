package me.totalfreedom.totalfreedommod.cmd;

import java.util.Optional;

import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.totalfreedommod.shop.ShopItem;
import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.util.FLog;

abstract class ShopAbilityCommand extends TFCommand
{
    protected void giveShopItem(Player player, String itemId)
    {
        final Optional<ShopItem> item = requireOwnedItem(player, itemId);
        if (item.isEmpty())
            return;

        try
        {
            if (!plugin().shop().givePurchasedItem(player, item.get()))
            {
                msg(player, "<red>You have not unlocked <item>. Purchase it from <white>/shop<red> first.",
                        Placeholder.unparsed("item", item.get().name()));
                return;
            }
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not give shop item to {}", player.getName(), ex);
            msg(player, "<red>The shop could not verify your ownership.");
        }
    }

    protected Optional<ShopItem> requireOwnedItem(Player player, String itemId)
    {
        try
        {
            final ShopManager shop = plugin().shop();
            final ShopItem item = shop.findItem(itemId)
                    .orElseThrow(() -> new IllegalStateException("Shop item is not registered: " + itemId));

            if (!shop.hasPurchased(player.getName(), item.id()))
            {
                msg(player, "<red>You have not unlocked <item>. Purchase it from <white>/shop<red> first.",
                        Placeholder.unparsed("item", item.name()));
                return Optional.empty();
            }

            return Optional.of(item);
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not verify shop ownership for {}", player.getName(), ex);
            msg(player, "<red>The shop could not verify your ownership.");
            return Optional.empty();
        }
    }
}
