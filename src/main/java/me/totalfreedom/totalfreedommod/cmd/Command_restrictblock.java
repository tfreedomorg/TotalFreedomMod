package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;

import me.totalfreedom.api.cmd.FCommand;
import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.blocking.BlockBlocker;
import me.totalfreedom.totalfreedommod.cmd.internal.FuzzyMatch;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;

@Command(name = "restrictblock", description = "Control which blocks players can place.",
        usage = "/<command> [on | off | block <block> | remove <block> | clear]", aliases = {"rb"})
@Permission(permission = "tfm.admin.restrictblock")
public class Command_restrictblock extends FCommand
{

    @Callback
    public void showStatus(CommandSender sender)
    {
        final boolean enabled = ConfigEntry.BLOCK_BLOCKER_ENABLED.getBoolean();

        msg(sender, "<gray>BlockBlocker <status:'<green>enabled':'<red>disabled'>.",
                Formatter.booleanChoice("status", enabled));
        msg(sender, "<gray>Currently blocked block types:");
        msg(sender, "<types>", MessageUtils.joinedList("types",
                blockBlocker().getBlockedBlockTypes().stream().map(material -> material.key().asString()).toList(),
                NamedTextColor.WHITE));
    }

    @Callback
    @Subcommand("on")
    public void enableBlockBlocker(CommandSender sender)
    {
        setBlockBlockerState(sender, true);
    }

    @Callback
    @Subcommand("off")
    public void disableBlockBlocker(CommandSender sender)
    {
        setBlockBlockerState(sender, false);
    }

    @Callback
    @Subcommand("block")
    public void blockBlockType(CommandSender sender, @Resolve(value = "Material", strategy = "blocks") Material type)
    {
        if (blockBlocker().isBlockTypeBlocked(type))
        {
            msg(sender, "<gray><type> is already a blocked block type.",
                    MessageUtils.unparsed("type", type.key().asString()));
            return;
        }

        blockBlocker().blockBlockType(type);
        showStatus(sender);
    }

    @Callback
    @Subcommand("remove")
    public void removeBlockedBlockType(CommandSender sender, @Resolve(value = "Material", strategy = "blocks") Material type)
    {
        if (!blockBlocker().isBlockTypeBlocked(type))
        {
            msg(sender, "<gray><type> is not currently restricted.",
                    MessageUtils.unparsed("type", type.key().asString()));
            return;
        }

        blockBlocker().removeBlockedBlockType(type);
        showStatus(sender);
    }

    @Completer(value = "block", position = 0)
    public List<String> completeBlockTypes(CommandSender sender, String partial)
    {
        return blockTypeCandidates(partial);
    }

    @Completer(value = "remove", position = 0)
    public List<String> completeBlockedBlockTypes(CommandSender sender, String partial)
    {
        final List<String> blockedBlockTypes = blockBlocker().getBlockedBlockTypes().stream()
                .map(material -> material.key().value())
                .toList();

        return FuzzyMatch.filter(blockedBlockTypes, partial);
    }

    @Callback
    @Subcommand("clear")
    public void clearBlockedBlockTypes(CommandSender sender)
    {
        blockBlocker().clearBlockedBlockTypes();
        showStatus(sender);
    }

    private BlockBlocker blockBlocker()
    {
        return plugin().services().require(BlockBlocker.class);
    }

    private List<String> blockTypeCandidates(String partial)
    {
        final List<String> blockTypes = Registry.MATERIAL.stream()
                .filter(Material::isBlock)
                .filter(material -> material.key().namespace().equals("minecraft"))
                .map(material -> material.key().value())
                .sorted()
                .toList();

        return FuzzyMatch.filter(blockTypes, partial);
    }

    private void setBlockBlockerState(CommandSender sender, boolean enabled)
    {
        ConfigEntry.BLOCK_BLOCKER_ENABLED.setBoolean(enabled);
        plugin().config().save();
        showStatus(sender);
    }
}
