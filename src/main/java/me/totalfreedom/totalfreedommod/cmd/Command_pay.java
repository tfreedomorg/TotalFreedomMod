package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.TStatus;

@Command(name = "pay", description = "Pay another player from your wallet.", usage = "/pay <player> <amount>")
public class Command_pay extends TFCommand
{
    @Callback
    public void pay(Player sender, Player recipient, int amount)
    {
        if (sender.getUniqueId().equals(recipient.getUniqueId()))
        {
            msg(sender, "<red>You cannot pay yourself.");
            return;
        }

        if (amount <= 0)
        {
            msg(sender, "<red>The amount must be greater than zero.");
            return;
        }

        final IEcoPlayer senderEconomy = plugin().economy().getEcoPlayer(sender);
        final IEcoPlayer recipientEconomy = plugin().economy().getEcoPlayer(recipient);
        if (recipientEconomy.getWallet().balance() > Integer.MAX_VALUE - amount)
        {
            msg(sender, "<red><player>'s wallet cannot hold that many coins.",
                    Placeholder.unparsed("player", recipient.getName()));
            return;
        }

        final var transaction = senderEconomy.getWallet().pay(recipientEconomy, amount);
        if (transaction.status() == TStatus.INSUFFICIENT_FUNDS)
        {
            msg(sender, "<red>You do not have enough coins in your wallet.");
            return;
        }
        if (transaction.status() != TStatus.SUCCESS)
        {
            msg(sender, "<red>That is not a valid payment amount.");
            return;
        }

        plugin().economy().save();
        msg(sender, "<green>Paid <amount> coins to <player>. Your wallet now has <balance> coins.",
                Formatter.number("amount", amount),
                Placeholder.unparsed("player", recipient.getName()),
                Formatter.number("balance", senderEconomy.getWallet().balance()));
        msg(recipient, "<green><player> paid you <amount> coins. Your wallet now has <balance> coins.",
                Placeholder.unparsed("player", sender.getName()),
                Formatter.number("amount", amount),
                Formatter.number("balance", recipientEconomy.getWallet().balance()));
    }
}
