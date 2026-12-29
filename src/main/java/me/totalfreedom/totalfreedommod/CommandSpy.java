package me.totalfreedom.totalfreedommod;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import me.totalfreedom.totalfreedommod.player.PlayerData;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.SoundCategory;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.format.NamedTextColor;

import me.totalfreedom.api.display.Displayable;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.util.FUtil;

public class CommandSpy extends FreedomService
{
    private final Set<UUID> unspied = new HashSet<>();

    public CommandSpy(FreedomPlugin plugin)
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

    /**
     * Runs {@code action} without showing /cmdspy any command {@code player} sends during it.
     */
    public void runUnspied(Player player, Runnable action)
    {
        unspied.add(player.getUniqueId());

        try
        {
            action.run();
        }
        finally
        {
            unspied.remove(player.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent event)
    {
        final Player commandSender = event.getPlayer();

        if (unspied.contains(commandSender.getUniqueId()))
            return;

        final boolean senderIsAdmin = plugin.ranks().isAdmin(commandSender);

        for (Player player : plugin.players().getOnlineStaff())
        {
            final PlayerData playerData = plugin.players().getData(player);
            if (!playerData.isCommandSpy())
            {
                continue;
            }

            if (player.equals(commandSender))
            {
                continue;
            }

            if (!playerData.getCommandSpyMode().shows(senderIsAdmin))
            {
                continue;
            }

            final PlayerData data = plugin.players().getData(player);
            final String command = event.getMessage();
            final boolean alert = data.commandSpyAlertMatches(command);
            final Component message = alert
                    ? Component.text(commandSender.getName() + ": " + command, NamedTextColor.RED).decorate(TextDecoration.BOLD)
                    : Component.text(commandSender.getName() + ": " + command, NamedTextColor.GRAY);

            if (!senderIsAdmin)
            {
                FUtil.playerMsg(player, message);
                if (alert)
                {
                    player.playSound(player.getLocation(), data.getCommandSpyAlertSound(), SoundCategory.MASTER, 1.0F, 1.0F);
                }
                continue;
            }

            final Displayable display = plugin.ranks().getDisplay(commandSender);
            String prefix = MessageUtils.toPlainText(display.getColoredTag()).trim();
            if (prefix.isEmpty())
            {
                final String tag = display.getTag();
                prefix = tag != null ? tag : "";
            }

            FUtil.playerMsg(player, Component.empty()
                    .append(prefix.isEmpty() ? Component.empty() : Component.text(prefix + " ", display.getColor()))
                    .append(message));
            if (alert)
            {
                player.playSound(player.getLocation(), data.getCommandSpyAlertSound(), SoundCategory.MASTER, 1.0F, 1.0F);
            }
        }
    }
}
