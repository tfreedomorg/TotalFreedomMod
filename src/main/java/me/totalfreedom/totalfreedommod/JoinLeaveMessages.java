package me.totalfreedom.totalfreedommod;

import java.util.Collection;

import me.totalfreedom.api.player.IJoinLeaveMessages;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.totalfreedommod.util.FUtil;

public class JoinLeaveMessages extends FreedomService implements IJoinLeaveMessages
{
    public JoinLeaveMessages(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
    }

    @Override
    public void onStop()
    {
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(final PlayerJoinEvent event)
    {
        final Player player = event.getPlayer();
        event.joinMessage(null);
        if (!plugin.vanish().isVanished(player))
            broadcast(player, ConfigEntry.SERVER_PLAYER_JOIN_MESSAGE.getString(), server.getOnlinePlayers(), Component.empty(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerQuit(final PlayerQuitEvent event)
    {
        final Player player = event.getPlayer();
        event.quitMessage(null);
        if (!plugin.vanish().isVanished(player))
            broadcast(player, ConfigEntry.SERVER_PLAYER_LEAVE_MESSAGE.getString(), server.getOnlinePlayers(), Component.empty(), true);
    }

    @Override
    public void announceJoin(final Player subject, final Collection<? extends Player> viewers,
                             final Component tag, final boolean logToConsole)
    {
        broadcast(subject, ConfigEntry.SERVER_PLAYER_JOIN_MESSAGE.getString(), viewers, tag, logToConsole);

        if (isAdminOrDeveloper(subject))
        {
            final Component loginMessage = Component.textOfChildren(tag, plugin.ranks().formatLoginMessage(subject));
            viewers.forEach(viewer -> FUtil.playerMsg(viewer, loginMessage));
            if (logToConsole)
                server.getConsoleSender().sendMessage(loginMessage);
        }
    }

    @Override
    public void announceQuit(final Player subject, final Collection<? extends Player> viewers,
                             final Component tag, final boolean logToConsole)
    {
        broadcast(subject, ConfigEntry.SERVER_PLAYER_LEAVE_MESSAGE.getString(), viewers, tag, logToConsole);
    }

    @Override
    public void relayJoinToDiscord(final Player subject)
    {
        final DiscordBridge discord = plugin.services().require(DiscordBridge.class);
        discord.sendPlayerStatusMessage(subject.getName(), ConfigEntry.DISCORD_PLAYER_JOIN_MESSAGE);

        if (isAdminOrDeveloper(subject))
            discord.relayLoginMessage(plugin.ranks().formatLoginMessage(subject));
    }

    @Override
    public void relayQuitToDiscord(final Player subject)
    {
        plugin.services().require(DiscordBridge.class).sendPlayerStatusMessage(subject.getName(), ConfigEntry.DISCORD_PLAYER_LEAVE_MESSAGE);
    }

    /**
     * Whether this player's join and leave are worth announcing: staff, or anyone carrying an
     * announceable title. Titles replaced the hardcoded developer list this used to consult.
     */
    private boolean isAdminOrDeveloper(final Player player)
    {
        return plugin.ranks().isAdmin(player)
                || (plugin.titles() != null && plugin.titles().getDisplayTitle(player) != null);
    }

    /**
     * Sends a join/leave notice, starting with {@code tag}, to each of {@code viewers} and to the
     * console with {@code logToConsole}. The subject always sees their own message; viewers who
     * have disabled join/leave messages still receive it when the subject is an admin, so admin
     * presence is never hideable.
     */
    private void broadcast(final Player subject, final String miniMessage, final Collection<? extends Player> viewers,
                           final Component tag, final boolean logToConsole)
    {
        final boolean subjectIsAdmin = isAdminOrDeveloper(subject);
        final Component message = Component.textOfChildren(tag,
                MessageUtils.formatWithPlaceholders(miniMessage, Placeholder.unparsed("player", subject.getName())));

        viewers.stream()
               .filter(viewer -> viewer.getUniqueId().equals(subject.getUniqueId())
                       || subjectIsAdmin
                       || plugin.players().getData(viewer).isJoinLeaveMessagesEnabled())
               .forEach(viewer -> FUtil.playerMsg(viewer, message));

        // The console gets every notice it's asked for, so the log shows who joined and left, vanished or not
        if (logToConsole)
            server.getConsoleSender().sendMessage(message);
    }
}
