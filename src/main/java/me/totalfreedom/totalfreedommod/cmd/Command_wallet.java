package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "wallet", description = "Check a wallet balance.", usage = "/wallet [player]", aliases = {"bal", "balance"})
public class Command_wallet extends TFCommand
{
    @Callback
    public void wallet(Player player)
    {
        final int balance = plugin().economy().getEcoPlayer(player).getWalletBalance();
        msg(player, "<gold>Wallet balance: <yellow><balance> coins.",
                Formatter.number("balance", balance));
    }

    @Callback
    public void walletOther(CommandSender sender, Player target)
    {
        final int balance = plugin().economy().getEcoPlayer(target).getWalletBalance();
        msg(sender, "<gold><player>'s wallet balance: <yellow><balance> coins.",
                Placeholder.unparsed("player", target.getName()),
                Formatter.number("balance", balance));
    }
}
