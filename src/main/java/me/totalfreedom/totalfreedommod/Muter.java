package me.totalfreedom.totalfreedommod;

import java.util.List;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import me.totalfreedom.totalfreedommod.cmd.internal.CommandHolder;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.util.FSync;

public class Muter extends FreedomService
{

    public static final List<String> MUTE_COMMANDS = List.of("say", "me", "msg", "tell", "reply", "r", "mail", "broadcast", ",");

    public Muter(FreedomPlugin plugin)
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

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAsyncPlayerChatEvent(AsyncChatEvent event)
    {
        if (shouldCancelChat(event.getPlayer()))
        {
            event.setCancelled(true);
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOW)
    public void onLegacyAsyncPlayerChat(AsyncPlayerChatEvent event)
    {
        if (shouldCancelChat(event.getPlayer()))
        {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShushedPlayerChat(final AsyncChatEvent event)
    {
        final Player sender = event.getPlayer();
        final PlayerData data = plugin.players().getData(sender);

        if (!data.isShushed() || plugin.ranks().isAdmin(sender))
            return;

        event.viewers().removeIf(viewer -> viewer instanceof Player player
                && !canSeeShushedMessage(sender, player));
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLegacyShushedPlayerChat(final AsyncPlayerChatEvent event)
    {
        final Player sender = event.getPlayer();
        final PlayerData data = plugin.players().getData(sender);

        if (!data.isShushed() || plugin.ranks().isAdmin(sender))
            return;

        try
        {
            event.getRecipients().removeIf(player -> !canSeeShushedMessage(sender, player));
        }
        catch (UnsupportedOperationException ex)
        {
            event.setCancelled(true);
        }
    }

    private boolean canSeeShushedMessage(final Player sender, final Player viewer)
    {
        return sender.getUniqueId().equals(viewer.getUniqueId()) || plugin.ranks().isAdmin(viewer);
    }

    private boolean shouldCancelChat(Player player)
    {
        PlayerData playerData = plugin.players().getData(player);

        if (!playerData.isMuted())
        {
            return false;
        }

        if (plugin.ranks().isAdmin(player))
        {
            playerData.setMuted(false);
            return false;
        }

        FSync.playerMsg(player, "You are muted, STFU! - You will be unmuted in 5 minutes.");
        return true;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent event)
    {
        final Player player = event.getPlayer();
        final PlayerData playerData = plugin.players().getData(player);

        // Block commands if player is muted or shushed
        if (!playerData.isMuted() && !playerData.isShushed())
            return;

        final String message = event.getMessage();
        if (plugin.ranks().isAdmin(player))
        {
            playerData.setMuted(false);
            return;
        }

        String cmdName = message.split(" ")[0].toLowerCase();
        if (cmdName.startsWith("/"))
            cmdName = cmdName.substring(1);

        final Command command = server.getCommandMap().getCommand(cmdName);
        if (command != null)
            cmdName = command.getName().toLowerCase();

        if (isMuteCommand(cmdName))
        {
            if (playerData.isMuted())
                player.sendMessage(Component.text("That command is blocked while you are muted.", NamedTextColor.RED));

            event.setCancelled(true);
        }
    }

    /**
     * Whether {@code label} is one of the {@link #MUTE_COMMANDS} or an alias of one. TFM's and
     * Sundries' aliases need their own check, because the command map treats each as a command
     * of its own.
     */
    private static boolean isMuteCommand(String label)
    {
        return MUTE_COMMANDS.stream()
                            .anyMatch(name -> name.equals(label) || CommandHolder.listAliases(name).contains(label));
    }
}
