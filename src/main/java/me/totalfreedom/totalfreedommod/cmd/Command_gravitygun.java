package me.totalfreedom.totalfreedommod.cmd;

import java.io.IOException;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.totalfreedommod.util.FLog;

@Command(name = "gravitygun", description = "Get or configure the Gravity Gun.", usage = "/gravitygun [optin|optout]")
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
