package me.totalfreedom.totalfreedommod.cmd;

import java.io.IOException;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.totalfreedommod.util.FLog;

@Command(name = "gravitygun", description = "Get or configure the Gravity Gun.", usage = "/gravitygun [optin|optout|release <player>]")
public class Command_gravitygun extends ShopAbilityCommand
{
    @Callback
    public void gravityGun(Player player)
    {
        giveShopItem(player, "gravitygun");
    }

    @Callback
    @Subcommand("optin")
    public void optIn(Player player)
    {
        setPlayerConsent(player, true);
    }

    @Callback
    @Subcommand("optout")
    public void optOut(Player player)
    {
        setPlayerConsent(player, false);
    }

    @Callback
    @Subcommand("release")
    @Permission(permission = "tfm.admin.gravitygun.release")
    public void release(CommandSender sender, Player target)
    {
        plugin().shop().forceReleaseGravityGunTarget(target);
        msg(sender, "<green>Reset Gravity Gun effects on <player>.",
                Placeholder.unparsed("player", target.getName()));
        msg(target, "<yellow>Your Gravity Gun effects were manually reset by an admin.");
    }

    private void setPlayerConsent(Player player, boolean optedIn)
    {
        try
        {
            final boolean changed = plugin().shop().setGravityGunPlayerOptIn(player, optedIn);
            if (!changed)
            {
                msg(player, optedIn
                        ? "<yellow>You have already opted in to Gravity Gun effects."
                        : "<yellow>You are already opted out of Gravity Gun effects.");
                return;
            }

            msg(player, optedIn
                    ? "<green>You opted in to being carried by Gravity Guns. Press sneak to break free."
                    : "<green>You opted out of Gravity Gun effects and will no longer be targetable.");
        }
        catch (IOException | IllegalStateException ex)
        {
            FLog.error("Could not update Gravity Gun consent for {}", player.getName(), ex);
            msg(player, "<red>Your Gravity Gun preference could not be saved.");
        }
    }
}
