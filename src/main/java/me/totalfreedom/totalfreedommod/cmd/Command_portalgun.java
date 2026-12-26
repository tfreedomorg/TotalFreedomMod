package me.totalfreedom.totalfreedommod.cmd;

import java.util.Locale;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Subcommand;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.totalfreedommod.shop.items.PortalGun;
import me.totalfreedom.totalfreedommod.util.FLog;

@Command(name = "portalgun", description = "Get a Portal Gun or configure it.", usage = "/portalgun [menu|mode <any|restrictive>]")
public class Command_portalgun extends ShopAbilityCommand
{
    @Callback
    public void portalGun(Player player)
    {
        giveShopItem(player, "portalstick");
    }

    @Callback
    @Subcommand("menu")
    public void menu(Player player)
    {
        try
        {
            plugin().shop().openPortalGunMenu(player);
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not open Portal Gun menu for {}", player.getName(), ex);
            msg(player, "<red>The shop is currently unavailable.");
        }
    }

    @Callback
    @Subcommand("mode")
    public void mode(Player player, PortalGun.Mode mode)
    {
        if (requireOwnedItem(player, PortalGun.ITEM.id()).isEmpty())
            return;

        try
        {
            final boolean changed = plugin().shop().setPortalGunMode(player, mode);
            msg(player,
                    changed
                            ? "<green>Portal Gun mode set to <mode>."
                            : "<yellow>Portal Gun mode is already <mode>.",
                    Placeholder.unparsed("mode", mode.name().toLowerCase(Locale.ROOT)));
        }
        catch (IllegalArgumentException ex)
        {
            msg(player, "<red>Hold the Portal Gun in your main hand to change its mode.");
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not set Portal Gun mode for {}", player.getName(), ex);
            msg(player, "<red>Your Portal Gun mode could not be changed.");
        }
    }
}
