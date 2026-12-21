package me.totalfreedom.api;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * Formats and sends MiniMessage text the way TFM's own commands do.
 */
public interface IMessenger
{
    /**
     * Parses {@code message}, leaving anything that isn't a known tag, such as
     * {@code <player>} in a usage line, as plain text. Put player input in {@code resolvers},
     * never in {@code message}.
     */
    Component parse(String message, TagResolver... resolvers);

    void send(CommandSender target, String message, TagResolver... resolvers);

    /**
     * Broadcasts {@code action} to the server as something {@code sender} did.
     */
    void adminAction(CommandSender sender, String action, TagResolver... resolvers);
}
