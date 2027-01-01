package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;
import java.util.Locale;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Completer;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.api.util.FuzzyMatch;
import me.totalfreedom.totalfreedommod.fun.ChatReaction;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

@Command(name = "reaction", description = "Change your chat reaction settings.",
        usage = "/reaction toggle <sound|title_bar> | blacklist <add|remove|list> [username] | link <bot> <recipient> | link list | unlink <bot>")
public class Command_reaction extends TFCommand
{
    @Callback
    @Subcommand("toggle sound")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.player.list")
    public void toggleSound(Player player)
    {
        final boolean enabled = plugin().services().require(ChatReaction.class).toggleSound(player);
        msg(player, "<gray>Reaction sounds are now <status:enabled:disabled>.",
                Formatter.booleanChoice("status", enabled));
    }

    @Callback
    @Subcommand("toggle title_bar")
    @Permission(source = SourceType.ONLY_IN_GAME, permission = "tfm.player.list")
    public void toggleTitleBar(Player player)
    {
        final boolean enabled = plugin().services().require(ChatReaction.class).toggleTitleBar(player);
        msg(player, "<gray>The reaction bar is now <status:enabled:disabled>.",
                Formatter.booleanChoice("status", enabled));
    }

    @Completer(value = "toggle", position = 0)
    public List<String> completeToggle(CommandSender sender, String partial)
    {
        return List.of("sound", "title_bar")
                .stream()
                .filter(option -> option.startsWith(partial.toLowerCase(Locale.ROOT)))
                .toList();
    }

    @Callback
    @Subcommand("blacklist add")
    @Permission(permission = "tfm.admin.chatreaction")
    public void blacklistAdd(CommandSender sender, String username)
    {
        modifyBlacklist(sender, username, true);
    }

    @Completer(value = "blacklist add", position = 0)
    public List<String> completeBlacklistAdd(CommandSender sender, String partial)
    {
        return NameCandidates.online(server(), partial);
    }

    @Callback
    @Subcommand("blacklist remove")
    @Permission(permission = "tfm.admin.chatreaction")
    public void blacklistRemove(CommandSender sender, String username)
    {
        modifyBlacklist(sender, username, false);
    }

    @Completer(value = "blacklist remove", position = 0)
    public List<String> completeBlacklistRemove(CommandSender sender, String partial)
    {
        return FuzzyMatch.filter(
                plugin().services().require(ChatReaction.class).getBlacklistedUsernames(),
                partial);
    }

    @Callback
    @Subcommand("blacklist list")
    @Permission(permission = "tfm.admin.chatreaction")
    public void blacklistList(CommandSender sender)
    {
        final List<String> usernames = plugin().services().require(ChatReaction.class).getBlacklistedUsernames();
        if (usernames.isEmpty())
        {
            msg(sender, "<gray>The chat reaction blacklist is empty.");
            return;
        }

        msg(sender, "<gray>Chat reaction blacklist: <players>",
                Placeholder.unparsed("players", String.join(", ", usernames)));
    }

    @Callback
    @Subcommand("link")
    @Permission(permission = "tfm.admin.chatreaction")
    public void link(CommandSender sender, String bot, String recipient)
    {
        try
        {
            final ChatReaction reaction = plugin().services().require(ChatReaction.class);
            if (!reaction.linkPlayers(bot, recipient))
            {
                msg(sender, "<red>That link already exists or one of those players is already linked.");
                return;
            }

            msg(sender, "<gray>Linked chat reaction bot <bot> to <recipient>.",
                Placeholder.unparsed("bot", bot),
                Placeholder.unparsed("recipient", recipient));
        }
        catch (IllegalArgumentException ex)
        {
            msg(sender, "<red>That is not a valid Minecraft username.");
        }
    }

    @Completer(value = "link", position = 0)
    public List<String> completeLinkBot(CommandSender sender, String partial)
    {
        return NameCandidates.online(server(), partial);
    }

    @Completer(value = "link", position = 1)
    public List<String> completeLinkRecipient(CommandSender sender, String partial)
    {
        return NameCandidates.online(server(), partial);
    }

    @Callback
    @Subcommand("link list")
    @Permission(permission = "tfm.admin.chatreaction")
    public void linkList(CommandSender sender)
    {
        final List<String> links = plugin().services().require(ChatReaction.class).getLinks();
        msg(sender, links.isEmpty()
            ? "<gray>No chat reaction links exist."
            : "<gray>Chat reaction links: <links>",
            Placeholder.unparsed("links", String.join(", ", links)));
    }

    @Callback
    @Subcommand("unlink")
    @Permission(permission = "tfm.admin.chatreaction")
    public void unlink(CommandSender sender, String bot)
    {
        try
        {
            final ChatReaction reaction = plugin().services().require(ChatReaction.class);
            if (!reaction.unlinkPlayer(bot))
            {
                msg(sender, "<red><bot> is not linked.", Placeholder.unparsed("bot", bot));
                return;
            }

            msg(sender, "<gray>Unlinked chat reaction bot <bot>.",
                Placeholder.unparsed("bot", bot));
        }
        catch (IllegalArgumentException ex)
        {
            msg(sender, "<red>That is not a valid Minecraft username.");
        }
    }

    @Completer(value = "unlink", position = 0)
    public List<String> completeUnlink(CommandSender sender, String partial)
    {
        return FuzzyMatch.filter(
            plugin().services().require(ChatReaction.class).getLinks()
                .stream()
                .map(link -> link.substring(0, link.indexOf(':')))
                .toList(),
            partial);
    }

    private void modifyBlacklist(CommandSender sender, String username, boolean add)
    {
        try
        {
            final ChatReaction reaction = plugin().services().require(ChatReaction.class);
            final boolean changed = add
                    ? reaction.addBlacklistedUsername(username)
                    : reaction.removeBlacklistedUsername(username);
            if (!changed)
            {
                msg(sender, add
                                ? "<gray><player> is already blacklisted."
                                : "<gray><player> is not blacklisted.",
                        Placeholder.unparsed("player", username));
                return;
            }

            msg(sender, add
                            ? "<gray>Blacklisted <player> from chat reactions."
                            : "<gray>Removed <player> from the chat reaction blacklist.",
                    Placeholder.unparsed("player", username));
        }
        catch (IllegalArgumentException ex)
        {
            msg(sender, "<red>That is not a valid Minecraft username.");
        }
    }

}
