package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import me.totalfreedom.api.IMessenger;
import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.util.FUtil;

public final class Messenger implements IMessenger
{
    private static final Component ANONYMOUS_ADMIN = Component.text("An admin");

    private final FreedomPlugin plugin;

    public Messenger(final FreedomPlugin plugin)
    {
        this.plugin = plugin;
    }

    @Override
    public Component parse(final String message, final TagResolver... resolvers)
    {
        return MessageUtils.parse(message, resolvers);
    }

    @Override
    public void send(final CommandSender target, final String message, final TagResolver... resolvers)
    {
        MessageUtils.send(target, message, resolvers);
    }

    /**
     * Broadcasts {@code action} under {@code sender}'s name. A vanished admin is named only to the
     * console and to whoever can see them; everyone else reads "An admin".
     */
    @Override
    public void adminAction(final CommandSender sender, final String action, final TagResolver... resolvers)
    {
        final Component parsed = parse(action, resolvers);

        if (!(sender instanceof Player actor) || !plugin.vanish().isVanished(actor))
        {
            FUtil.adminAction(sender.name(), parsed);
            return;
        }

        final Component named = FUtil.adminActionMessage(sender.name(), parsed);
        final Component anonymous = FUtil.adminActionMessage(ANONYMOUS_ADMIN, parsed);

        Bukkit.getConsoleSender().sendMessage(named);
        Bukkit.getOnlinePlayers().forEach(viewer -> viewer.sendMessage(plugin.vanish().canSee(viewer, actor) ? named : anonymous));
    }
}
