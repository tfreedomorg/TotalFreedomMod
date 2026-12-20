package me.totalfreedom.totalfreedommod.cmd.resolver;

import me.totalfreedom.totalfreedommod.PluginProvider;
import me.totalfreedom.api.cmd.FCommand;
import me.totalfreedom.api.cmd.resolver.AbstractArgumentResolver;
import me.totalfreedom.api.cmd.resolver.ArgumentResolutionException;
import me.totalfreedom.totalfreedommod.player.PlayerList;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.util.AdventureUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

public class PlayerDataArgumentResolver implements AbstractArgumentResolver<PlayerData>
{
    private PlayerData resolveDefault(String arg)
    {
        final PlayerList api = PluginProvider.get().players();
        PlayerData data;

        // UUID
        try
        {
            final UUID uuid = UUID.fromString(arg);
            data = api.getData(uuid);
        }
        // Username
        catch (IllegalArgumentException ex)
        {
            data = api.getData(arg);
        }

        // Nickname: exact display name match first, then prefix match
        if (data == null)
        {
            final String lowered = arg.toLowerCase();
            final List<Player> online = List.copyOf(Bukkit.getOnlinePlayers());
            final Player match = online.stream()
                                       .filter(player -> plainName(player).equals(lowered))
                                       .findFirst()
                                       .or(() -> online.stream()
                                                       .filter(player -> plainName(player).startsWith(lowered))
                                                       .findFirst())
                                       .orElseThrow(() -> new ArgumentResolutionException(MessageUtils.parse(FCommand.PLAYER_NOT_FOUND)));
            data = api.getData(match);
        }

        return data;
    }

    @Override
    public String name()
    {
        return "PlayerData";
    }

    @Override
    public List<String> suggestions()
    {
        return Bukkit.getOnlinePlayers().stream()
                     .map(Player::getName)
                     .sorted()
                     .toList();
    }

    @Override
    public PlayerData resolve(String arg, String strategy)
    {
        return resolveDefault(arg);
    }

    private static String plainName(Player player)
    {
        return AdventureUtil.componentToPlainText(player.displayName()).toLowerCase();
    }
}
