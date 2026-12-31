package me.totalfreedom.totalfreedommod.cmd.resolver;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.resolver.AbstractArgumentResolver;
import me.totalfreedom.api.util.PlayerMatch;
import me.totalfreedom.api.FreedomAPI;

/**
 * Completes part of an online player's name into the whole username, for commands that take a name
 * as text because its owner may be offline. Opt a parameter in with {@code @Resolve("PlayerName")}.
 */
public class PlayerNameArgumentResolver implements AbstractArgumentResolver<String>
{
    private final FreedomAPI plugin;

    public PlayerNameArgumentResolver(final FreedomAPI plugin)
    {
        this.plugin = plugin;
    }

    @Override
    public String name()
    {
        return "PlayerName";
    }

    /**
     * Without a sender there is no telling who may be matched, so the text is left as typed.
     */
    @Override
    public String resolve(final String arg, final String strategy)
    {
        return arg;
    }

    /**
     * @return {@code arg} if it is already the whole name of a player who has been here, so a full
     * name is never taken to mean someone else. Otherwise the name of the online player it matches,
     * or {@code arg} unchanged when it matches nobody.
     */
    @Override
    public String resolve(final String arg, final String strategy, final CommandSender sender)
    {
        if (plugin.players().getData(arg) != null || Bukkit.getOfflinePlayerIfCached(arg) != null)
            return arg;

        return PlayerMatch.find(plugin.vanish(), sender, arg)
                          .map(Player::getName)
                          .orElse(arg);
    }
}
