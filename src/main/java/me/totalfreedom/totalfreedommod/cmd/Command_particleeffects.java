package me.totalfreedom.totalfreedommod.cmd;

import java.io.IOException;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.totalfreedommod.shop.ParticleEffectService;

@Command(name = "particleeffects", description = "Browse particle effects or hide/show other players' effects.",
        usage = "/particleeffects | /particleeffects hide | /particleeffects show | /particleeffects toggle",
        aliases = {"particles"})
@Permission(permission = "tfm.player.particleeffects", source = SourceType.ONLY_IN_GAME)
public class Command_particleeffects extends TFCommand
{
    @Callback
    public void menu(Player player)
    {
        plugin().shop().openParticleEffectMenu(player);
    }

    @Callback
    @Subcommand("hide")
    public void hide(Player player)
    {
        setHidden(player, true);
    }

    @Callback
    @Subcommand("show")
    public void show(Player player)
    {
        setHidden(player, false);
    }

    @Callback
    @Subcommand("toggle")
    public void toggle(Player player)
    {
        try
        {
            final boolean hidden = plugin().services().require(ParticleEffectService.class).toggleHidden(player);
            msg(player, hidden
                    ? "<gray>Other players' particle effects are now hidden."
                    : "<gray>Other players' particle effects are now visible.");
        }
        catch (IOException ex)
        {
            msg(player, "<red>Could not save your particle effect visibility setting.");
        }
    }

    private void setHidden(Player player, boolean hidden)
    {
        try
        {
            plugin().services().require(ParticleEffectService.class).setHidden(player, hidden);
            msg(player, hidden
                    ? "<gray>Other players' particle effects are now hidden."
                    : "<gray>Other players' particle effects are now visible.");
        }
        catch (IOException ex)
        {
            msg(player, "<red>Could not save your particle effect visibility setting.");
        }
    }
}
