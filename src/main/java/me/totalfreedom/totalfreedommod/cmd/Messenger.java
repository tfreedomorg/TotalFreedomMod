package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import me.totalfreedom.api.IMessenger;
import me.totalfreedom.totalfreedommod.util.FUtil;

public final class Messenger implements IMessenger
{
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

    @Override
    public void adminAction(final CommandSender sender, final String action, final TagResolver... resolvers)
    {
        FUtil.adminAction(sender.name(), parse(action, resolvers));
    }
}
