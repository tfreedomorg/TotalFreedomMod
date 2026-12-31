package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.totalfreedommod.ProtectArea;
import me.totalfreedom.totalfreedommod.ProtectArea.ProtectedRegion;
import me.totalfreedom.totalfreedommod.bridge.WorldEditBridge;
import me.totalfreedom.api.cmd.CommandFailException;
import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Completer;
import me.totalfreedom.api.cmd.annotation.Greedy;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;

@Command(name = "protectarea",
        description = "Manage protected regions so that only superadmins can directly modify blocks within them. WorldEdit and other such plugins might bypass this.",
        usage = "/<command> <list | clear | create <name> | info <region> | update <region> | delete <region> | addowner <region> <player> | addmember <region> <player> | flag <region> <flag> [<allow|deny|command>]>",
        aliases = {"protectregion", "protect"})
public class Command_protectarea extends TFCommand
{
    private static final List<String> FLAG_NAMES = List.of(
        "build",
        "block-break",
        "block-place",
        "interact",
        "player-damage",
        "block-potions",
        "block-items",
        "command-on-entry",
        "command-on-exit",
        "blocked-cmds");

    @Callback
    @Permission(permission = "tfm.player.protectarea.info")
    public void help(final CommandSender sender)
    {
        checkEnabled();
        msg(sender, "<gray>Usage: /protectarea info <region>");
    }

    @Callback
    @Subcommand("list")
    @Permission(permission = "tfm.admin.protectregion")
    public void list(final CommandSender sender)
    {
        checkEnabled();

        final List<String> names = plugin().services().require(ProtectArea.class).getProtectedAreaNames();
        if (names.isEmpty())
        {
            msg(sender, "<gray>There are no protected regions.");
            return;
        }

        msg(sender, "<gray>Protected regions (<count>): <regions>",
            Formatter.number("count", names.size()),
            Placeholder.unparsed("regions", String.join(", ", names)));
    }

    @Callback
    @Subcommand("clear")
    @Permission(permission = "tfm.admin.protectregion")
    public void clear(final CommandSender sender)
    {
        checkEnabled();

        adminAction(sender, "<red>Clearing all protected regions");
        plugin().services().require(ProtectArea.class).clearProtectedAreas();
        msg(sender, "<gray>All protected regions have been cleared.");
    }

    @Callback
    @Subcommand("create")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.admin.protectregion")
    public void create(final Player sender, final String name)
    {
        checkEnabled();

        final WorldEditBridge.Region selection = getWorldEditSelection(sender);
        final ProtectedRegion region = plugin().services().require(ProtectArea.class).addProtectedArea(name, selection.min(), selection.max(), selection.world());

        if (region == null)
        {
            msg(sender, "<red>A protected region named '<name>' already exists.",
                Placeholder.unparsed("name", name));
            return;
        }

        adminAction(sender, "<red>Creating protected region '<name>'",
            Placeholder.unparsed("name", name));
        msg(sender, region.toString());
    }

    @Callback
    @Subcommand("update")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.admin.protectregion")
    public void update(final Player sender, final ProtectedRegion region)
    {
        checkEnabled();

        final WorldEditBridge.Region selection = getWorldEditSelection(sender);

        adminAction(sender, "<red>Updating protected region '<name>'",
            Placeholder.unparsed("name", region.getName()));
        msg(sender, plugin().services().require(ProtectArea.class).updateProtectedRegion(region, selection.min(), selection.max(), selection.world()).toString());
    }

    @Callback
    @Subcommand("info")
    @Permission(permission = "tfm.player.protectarea.info")
    public void info(final CommandSender sender)
    {
        checkEnabled();
        if (!(sender instanceof Player player))
            throw new CommandFailException("<red>Console must specify a protected region.");

        final List<ProtectedRegion> matching = plugin().services()
            .require(ProtectArea.class)
            .matchingRegions(player.getLocation());
        if (matching.isEmpty())
            throw new CommandFailException("<red>You are not inside a protected region.");

        if (matching.size() > 1)
        {
            final List<String> names = matching
                .stream()
                .map(ProtectedRegion::getName)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
            msg(sender, "<gray>You are inside multiple protected regions: <regions>",
                Placeholder.unparsed("regions", String.join(", ", names)));
            return;
        }

        info(sender, matching.getFirst());
    }

    @Callback
    @Subcommand("info")
    @Permission(permission = "tfm.player.protectarea.info")
    public void info(final CommandSender sender, final ProtectedRegion region)
    {
        checkEnabled();

        final World world = Bukkit.getWorld(region.getWorldUUID());
        final String worldName = world == null
            ? region.getWorldUUID().toString()
            : world.getName();
        msg(sender, "<gray>Protected region '<region>' in '<world>' world spans from "
                + "(<min_x>, <min_y>, <min_z>) to (<max_x>, <max_y>, <max_z>).",
            Placeholder.unparsed("region", region.getName()),
            Placeholder.unparsed("world", worldName),
            Formatter.number("min_x", region.getMinVector().getBlockX()),
            Formatter.number("min_y", region.getMinVector().getBlockY()),
            Formatter.number("min_z", region.getMinVector().getBlockZ()),
            Formatter.number("max_x", region.getMaxVector().getBlockX()),
            Formatter.number("max_y", region.getMaxVector().getBlockY()),
            Formatter.number("max_z", region.getMaxVector().getBlockZ()));
        msg(sender, "<gray>Owners: <owners>",
            Placeholder.unparsed("owners", formatSubjects(region.getOwners())));
        msg(sender, "<gray>Members: <members>",
            Placeholder.unparsed("members", formatSubjects(region.getMembers())));
        msg(sender, "<gray>Flags: <flags>",
            Placeholder.unparsed("flags", formatFlags(region)));
    }

    @Callback
    @Subcommand("delete")
    @Permission(permission = "tfm.admin.protectregion")
    public void delete(final CommandSender sender, final ProtectedRegion region)
    {
        checkEnabled();

        plugin().services().require(ProtectArea.class).removeProtectedArea(region);

        adminAction(sender, "<red>Deleting protected region '<name>'",
            Placeholder.unparsed("name", region.getName()));
        msg(sender, "<gray>Protected region '<name>' has been deleted.",
            Placeholder.unparsed("name", region.getName()));
    }

    @Callback
    @Subcommand("addowner")
    @Permission(permission = "tfm.player.protectarea.info")
    public void addOwner(final CommandSender sender, final ProtectedRegion region, final String playerName)
    {
        checkEnabled();
        requireMembershipManager(sender, region);
        final OfflinePlayer player = resolveOfflinePlayer(playerName);
        final String name = player.getName() == null ? playerName : player.getName();
        region.addOwner(player.getUniqueId(), name);
        plugin().services().require(ProtectArea.class).save();
        adminAction(sender, "<red>Adding owner '<player>' to protected region '<region>'",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
        msg(sender, "<gray><player> is now an owner of <region>.",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
    }

    @Callback
    @Subcommand("removeowner")
    @Permission(permission = "tfm.player.protectarea.info")
    public void removeOwner(final CommandSender sender, final ProtectedRegion region, final String playerName)
    {
        checkEnabled();
        requireMembershipManager(sender, region);
        final OfflinePlayer player = resolveOfflinePlayer(playerName);
        final String name = player.getName() == null ? playerName : player.getName();
        region.removeOwner(player.getUniqueId(), name);
        plugin().services().require(ProtectArea.class).save();
        adminAction(sender, "<red>Removing owner '<player>' from protected region '<region>'",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
        msg(sender, "<gray><player> is no longer an owner of <region>.",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
    }

    @Callback
    @Subcommand("addmember")
    @Permission(permission = "tfm.player.protectarea.info")
    public void addMember(final CommandSender sender, final ProtectedRegion region, final String playerName)
    {
        checkEnabled();
        requireMembershipManager(sender, region);
        final OfflinePlayer player = resolveOfflinePlayer(playerName);
        final String name = player.getName() == null ? playerName : player.getName();
        region.addMember(player.getUniqueId(), name);
        plugin().services().require(ProtectArea.class).save();
        adminAction(sender, "<red>Adding member '<player>' to protected region '<region>'",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
        msg(sender, "<gray><player> is now a member of <region>.",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
    }

    @Callback
    @Subcommand("removemember")
    @Permission(permission = "tfm.player.protectarea.info")
    public void removeMember(final CommandSender sender, final ProtectedRegion region, final String playerName)
    {
        checkEnabled();
        requireMembershipManager(sender, region);
        final OfflinePlayer player = resolveOfflinePlayer(playerName);
        final String name = player.getName() == null ? playerName : player.getName();
        region.removeMember(player.getUniqueId(), name);
        plugin().services().require(ProtectArea.class).save();
        adminAction(sender, "<red>Removing member '<player>' from protected region '<region>'",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
        msg(sender, "<gray><player> is no longer a member of <region>.",
            Placeholder.unparsed("player", name),
            Placeholder.unparsed("region", region.getName()));
    }

    @Callback
    @Subcommand("flag")
    @Permission(permission = "tfm.admin.protectregion")
    public void flag(final CommandSender sender, final ProtectedRegion region,
        final String flag, final @Greedy String value)
    {
        checkEnabled();
        final String normalizedFlag = flag.toLowerCase(Locale.ROOT);
        if (normalizedFlag.equals("command-on-entry"))
        {
            if (handleCommandListOperation(sender, region, value, normalizedFlag))
                return;
            region.addEntryCommand(value);
        }
        else if (normalizedFlag.equals("command-on-exit"))
        {
            if (handleCommandListOperation(sender, region, value, normalizedFlag))
                return;
            region.addExitCommand(value);
        }
        else if (normalizedFlag.equals("blocked-cmds"))
        {
            if (handleBlockedCommandOperation(sender, region, value))
                return;
            region.addBlockedCommand(value);
        }
        else
        {
            final String normalized = value.toLowerCase(Locale.ROOT);
            if (!normalized.equals("allow") && !normalized.equals("deny"))
                throw new CommandFailException("<red>State flag values must be 'allow' or 'deny'.");
            region.setFlag(normalizedFlag, normalized);
        }
        plugin().services().require(ProtectArea.class).save();
        adminAction(sender, "<red>Setting '<flag>' to '<value>' on protected region '<region>'",
            Placeholder.unparsed("flag", normalizedFlag),
            Placeholder.unparsed("value", value),
            Placeholder.unparsed("region", region.getName()));
        msg(sender, "<gray>Flag '<flag>' is now '<value>' on <region>.",
            Placeholder.unparsed("flag", normalizedFlag),
            Placeholder.unparsed("value", value),
            Placeholder.unparsed("region", region.getName()));
    }

    @Completer(value = "flag", position = 1)
    public List<String> completeFlag(final CommandSender sender, final String partial)
    {
        final String normalized = partial.toLowerCase(Locale.ROOT);
        return FLAG_NAMES.stream()
            .filter(flag -> flag.startsWith(normalized))
            .toList();
    }

    @Completer(value = "flag", position = 2, scope = Completer.Scope.ARGUMENT_TO_WORD)
    public List<String> completeFlagValue(final CommandSender sender, final String partial,
        final List<String> priorArgs)
    {
        final String flag = priorArgs.get(1).toLowerCase(Locale.ROOT);
        if (flag.equals("command-on-entry") || flag.equals("command-on-exit")
                || flag.equals("blocked-cmds"))
            return CommandCandidates.inner(server(), sender, partial);

        return List.of("allow", "deny").stream()
            .filter(value -> value.startsWith(partial.toLowerCase(Locale.ROOT)))
            .toList();
    }

    @Callback
    @Subcommand("flag")
    @Permission(permission = "tfm.admin.protectregion")
    public void unsetFlag(final CommandSender sender, final ProtectedRegion region, final String flag)
    {
        checkEnabled();
        final String normalizedFlag = flag.toLowerCase(Locale.ROOT);
        if (normalizedFlag.equals("command-on-entry"))
        {
            region.setEntryCommands(List.of());
        }
        else if (normalizedFlag.equals("command-on-exit"))
        {
            region.setExitCommands(List.of());
        }
        else if (normalizedFlag.equals("blocked-cmds"))
        {
            region.setBlockedCommands(List.of());
        }
        else
        {
            region.unsetFlag(normalizedFlag);
        }
        plugin().services().require(ProtectArea.class).save();
        adminAction(sender, "<red>Unsetting '<flag>' on protected region '<region>'",
            Placeholder.unparsed("flag", normalizedFlag),
            Placeholder.unparsed("region", region.getName()));
        msg(sender, "<gray>Flag '<flag>' was unset on <region>.",
            Placeholder.unparsed("flag", normalizedFlag),
            Placeholder.unparsed("region", region.getName()));
    }

    @Callback
    @Subcommand("flags")
    @Permission(permission = "tfm.admin.protectregion")
    public void flags(final CommandSender sender, final ProtectedRegion region)
    {
        checkEnabled();
        final List<String> values = region.getFlags()
            .entrySet()
            .stream()
            .map(entry -> String.format("%s=%s", entry.getKey(), entry.getValue()))
            .sorted(String.CASE_INSENSITIVE_ORDER)
            .toList();
        final List<String> commandValues = new java.util.ArrayList<>(values);
        region.getEntryCommands()
            .forEach(command -> commandValues.add(String.format("command-on-entry=%s", command)));
        region.getExitCommands()
            .forEach(command -> commandValues.add(String.format("command-on-exit=%s", command)));
        region.getBlockedCommands()
            .forEach(command -> commandValues.add(String.format("blocked-cmds=%s", command)));
        commandValues.sort(String.CASE_INSENSITIVE_ORDER);
        msg(sender, commandValues.isEmpty()
            ? "<gray>That protected region has no flags."
            : "<gray>Flags: <flags>",
            Placeholder.unparsed("flags", String.join(", ", commandValues)));
    }

    private void checkEnabled()
    {
        if (!ConfigEntry.PROTECTAREA_ENABLED.getBoolean())
            throw new CommandFailException("<gray>Protected areas are currently disabled in the TotalFreedomMod configuration.");
    }

    private WorldEditBridge.Region getWorldEditSelection(final Player player)
    {
        if (!plugin().bridges().require(WorldEditBridge.class).isWorldEditEnabled())
            throw new CommandFailException("<red>WorldEdit must be available in order to manage protected regions.");

        final WorldEditBridge.Region selection = plugin().bridges().require(WorldEditBridge.class).getSelection(player);
        if (selection == null)
            throw new CommandFailException("<red>Please select a region to protect using WorldEdit.");

        return selection;
    }

    private OfflinePlayer resolveOfflinePlayer(final String input)
    {
        try
        {
            final UUID uuid = UUID.fromString(input);
            return Bukkit.getOfflinePlayer(uuid);
        }
        catch (IllegalArgumentException ignored)
        {
            final Player online = Bukkit.getPlayerExact(input);
            return online != null ? online : Bukkit.getOfflinePlayer(input);
        }
    }

    private String formatCommands(final List<String> commands)
    {
        if (commands.isEmpty())
            return "none";
        final StringBuilder output = new StringBuilder();
        for (int index = 0; index < commands.size(); index++)
        {
            if (index > 0)
                output.append(", ");
            output.append(index + 1)
                .append(". ")
                .append(commands.get(index));
        }
        return output.toString();
    }

    private String formatSubjects(final java.util.Set<ProtectedRegion.Subject> subjects)
    {
        final List<String> names = subjects
            .stream()
            .map(ProtectedRegion.Subject::name)
            .sorted(String.CASE_INSENSITIVE_ORDER)
            .toList();
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private void requireMembershipManager(final CommandSender sender, final ProtectedRegion region)
    {
        if (plugin().ranks().isAdmin(sender))
            return;
        if (sender instanceof Player player && region.isOwner(player))
            return;
        throw new CommandFailException("<red>Only admins or owners of this protected region can manage its membership.");
    }

    private String formatFlags(final ProtectedRegion region)
    {
        final List<String> values = region.getFlags()
            .entrySet()
            .stream()
            .map(entry -> String.format("%s=%s", entry.getKey(), entry.getValue()))
            .sorted(String.CASE_INSENSITIVE_ORDER)
            .toList();
        final java.util.List<String> commandValues = new java.util.ArrayList<>(values);
        region.getEntryCommands()
            .forEach(command -> commandValues.add(String.format("command-on-entry=%s", command)));
        region.getExitCommands()
            .forEach(command -> commandValues.add(String.format("command-on-exit=%s", command)));
        region.getBlockedCommands()
            .forEach(command -> commandValues.add(String.format("blocked-cmds=%s", command)));
        commandValues.sort(String.CASE_INSENSITIVE_ORDER);
        return commandValues.isEmpty() ? "none" : String.join(", ", commandValues);
    }

    private boolean handleCommandListOperation(final CommandSender sender,
        final ProtectedRegion region, final String value, final String flag)
    {
        if (value.equalsIgnoreCase("list"))
        {
            final List<String> commands = flag.equals("command-on-entry")
                ? region.getEntryCommands()
                : region.getExitCommands();
            msg(sender, "<gray><flag> commands for <region>: <commands>",
                Placeholder.unparsed("flag", flag),
                Placeholder.unparsed("region", region.getName()),
                Placeholder.unparsed("commands", formatCommands(commands)));
            return true;
        }

        if (!value.toLowerCase(Locale.ROOT).startsWith("remove "))
            return false;

        final String rawIndex = value.substring("remove ".length()).trim();
        final int index;
        try
        {
            index = Integer.parseInt(rawIndex);
        }
        catch (NumberFormatException ex)
        {
            throw new CommandFailException("<red>Command index must be a number.");
        }

        final List<String> commands = flag.equals("command-on-entry")
            ? region.getEntryCommands()
            : region.getExitCommands();
        if (index < 1 || index > commands.size())
            throw new CommandFailException("<red>Command index is out of range.");

        if (flag.equals("command-on-entry"))
            region.removeEntryCommand(index - 1);
        else
            region.removeExitCommand(index - 1);

        plugin().services().require(ProtectArea.class).save();
        msg(sender, "<gray><flag> command <index> removed from <region>.",
            Placeholder.unparsed("flag", flag),
            Formatter.number("index", index),
            Placeholder.unparsed("region", region.getName()));
        return true;
    }

    private boolean handleBlockedCommandOperation(final CommandSender sender,
        final ProtectedRegion region, final String value)
    {
        if (value.equalsIgnoreCase("list"))
        {
            msg(sender, "<gray>Blocked commands for <region>: <commands>",
                Placeholder.unparsed("region", region.getName()),
                Placeholder.unparsed("commands", String.join(", ", region.getBlockedCommands())));
            return true;
        }

        if (!value.toLowerCase(Locale.ROOT).startsWith("remove "))
            return false;

        final String command = value.substring("remove ".length()).trim();
        if (command.isEmpty())
            throw new CommandFailException("<red>Specify a command to remove.");

        region.removeBlockedCommand(command);
        plugin().services().require(ProtectArea.class).save();
        msg(sender, "<gray>Command '<command>' is no longer blocked in <region>.",
            Placeholder.unparsed("command", command),
            Placeholder.unparsed("region", region.getName()));
        return true;
    }
}
