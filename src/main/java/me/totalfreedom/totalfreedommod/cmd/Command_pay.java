package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.totalfreedommod.fun.ChatReaction;

@Command(name = "pay", description = "Pay another player from your wallet.", usage = "/pay <player> <amount>")
public class Command_pay extends TFCommand
{
    @Callback
    public void pay(Player sender, Player recipient, long amount)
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

        final ChatReaction reaction = plugin().services().require(ChatReaction.class);
        final var fakePayment = reaction.fakePay(sender, recipient, amount);
        if (fakePayment.isPresent())
        {
            final ChatReaction.FakePayResult result = fakePayment.get();
            if (result.status() == ChatReaction.FakePayStatus.INSUFFICIENT_FUNDS)
            {
                msg(sender, "<red>You do not have enough coins in your wallet.");
                return;
            }
            if (result.status() == ChatReaction.FakePayStatus.BALANCE_LIMIT)
            {
                msg(sender, "<red><player>'s wallet cannot hold that many coins.",
                    Placeholder.unparsed("player", recipient.getName()));
                return;
            }
            msg(sender, "<green>Paid <amount> coins to <player>. Your wallet now has <balance> coins.",
                Formatter.number("amount", amount),
                Placeholder.unparsed("player", recipient.getName()),
                Formatter.number("balance", result.senderBalance()));
            msg(recipient, "<green><player> paid you <amount> coins. Your wallet now has <balance> coins.",
                Placeholder.unparsed("player", sender.getName()),
                Formatter.number("amount", amount),
                Formatter.number("balance", result.recipientBalance()));
            return;
        }

        final IEcoPlayer senderEconomy = plugin().economy().player(sender);
        final IEcoPlayer recipientEconomy = plugin().economy().player(recipient);
        final var transaction = plugin().economy().transfer(senderEconomy.wallet(), recipientEconomy.wallet(), amount, 0);
        if (transaction.status() == TStatus.INSUFFICIENT_FUNDS)
        {
            msg(sender, "<red>You do not have enough coins in your wallet.");
            return;
        }
        if (transaction.status() == TStatus.BALANCE_LIMIT)
        {
            msg(sender, "<red><player>'s wallet cannot hold that many coins.",
                    Placeholder.unparsed("player", recipient.getName()));
            return;
        }
        if (transaction.status() != TStatus.SUCCESS)
        {
            msg(sender, "<red>That is not a valid payment amount.");
            return;
        }

        msg(sender, "<green>Paid <amount> coins to <player>. Your wallet now has <balance> coins.",
                Formatter.number("amount", amount),
                Placeholder.unparsed("player", recipient.getName()),
                Formatter.number("balance", senderEconomy.wallet().balance()));
        msg(recipient, "<green><player> paid you <amount> coins. Your wallet now has <balance> coins.",
                Placeholder.unparsed("player", sender.getName()),
                Formatter.number("amount", amount),
                Formatter.number("balance", recipientEconomy.wallet().balance()));
    }
}
