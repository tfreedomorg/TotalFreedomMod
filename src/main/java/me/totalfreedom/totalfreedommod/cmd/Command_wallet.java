package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.totalfreedommod.fun.ChatReaction;

@Command(name = "wallet", description = "Check a wallet balance.", usage = "/wallet [player]", aliases = {"bal", "balance"})
public class Command_wallet extends TFCommand
{
    @Callback
    public void wallet(Player player)
    {
        final ChatReaction reaction = plugin().services().require(ChatReaction.class);
        final long balance = reaction.usesFakeBalance(player)
            ? reaction.fakeWalletBalance(player)
            : plugin().economy().player(player).wallet().balance();
        msg(player, "<gold>Wallet balance: <yellow><balance> coins.",
                Formatter.number("balance", balance));
    }

    @Callback
    public void walletOther(CommandSender sender, Player target)
    {
        final long balance = plugin().economy().player(target).wallet().balance();
        msg(sender, "<gold><player>'s wallet balance: <yellow><balance> coins.",
                Placeholder.unparsed("player", target.getName()),
                Formatter.number("balance", balance));
    }
}
