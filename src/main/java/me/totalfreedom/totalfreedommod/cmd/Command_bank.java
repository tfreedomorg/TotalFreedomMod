package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.ILoan;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.api.economy.TransferResult;
import java.time.Instant;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;

@Command(name = "bank",
         description = "Manage your wallet, checking account and savings account.",
         usage = "/bank [deposit <amount> | withdraw <amount> | save <amount> | unsave <amount>]")
public class Command_bank extends TFCommand
{
    @Callback
    public void accounts(final Player player)
    {
        final IEcoPlayer ecoPlayer = plugin().economy().player(player);
        final double apy = ecoPlayer.savings()
                                    .bank()
                                    .map(IBank::apyBasisPoints)
                                    .orElse(0) / 100.0;

        msg(player, """
                    <gold>Your accounts
                    <yellow>Wallet: <green><wallet> coins
                    <yellow>Checking: <green><checking> coins
                    <yellow>Savings: <green><savings> coins <gray>(earns <apy>% APY)

                    <yellow>Interest earned over your lifetime: <green><interest> coins
                    <yellow>Spent in the shop over your lifetime: <green><shop> coins

                    <aqua>/bank deposit <amount> <gray>moves coins from your wallet to checking
                    <aqua>/bank withdraw <amount> <gray>moves coins from checking to your wallet
                    <aqua>/bank save <amount> <gray>moves coins from checking to savings
                    <aqua>/bank unsave <amount> <gray>moves coins from savings to checking
                    <gray>Loan installments are collected from checking, so keep it funded. A missed installment costs a late fee.
                    """,
            balances(ecoPlayer),
            Formatter.number("apy", apy),
            Formatter.number("interest", ecoPlayer.interestEarned()),
            Formatter.number("shop", ecoPlayer.shopSpent()));

        plugin().economy().loans(ecoPlayer)
                .forEach(loan -> describeLoan(player, loan));
    }

    @Callback
    @Subcommand("deposit")
    public void deposit(final Player player, final long amount)
    {
        final IEcoPlayer ecoPlayer = plugin().economy().player(player);

        move(player, ecoPlayer, ecoPlayer.wallet(), ecoPlayer.checking(), amount,
            "<red>You do not have enough coins in your wallet.",
            "<green>Deposited <amount> coins into your checking account.");
    }

    @Callback
    @Subcommand("withdraw")
    public void withdraw(final Player player, final long amount)
    {
        final IEcoPlayer ecoPlayer = plugin().economy().player(player);

        move(player, ecoPlayer, ecoPlayer.checking(), ecoPlayer.wallet(), amount,
            "<red>You do not have enough coins in your checking account.",
            "<green>Withdrew <amount> coins into your wallet.");
    }

    @Callback
    @Subcommand("save")
    public void save(final Player player, final long amount)
    {
        final IEcoPlayer ecoPlayer = plugin().economy().player(player);

        move(player, ecoPlayer, ecoPlayer.checking(), ecoPlayer.savings(), amount,
            "<red>You do not have enough coins in your checking account.",
            "<green>Moved <amount> coins into your savings account.");
    }

    @Callback
    @Subcommand("unsave")
    public void unsave(final Player player, final long amount)
    {
        final IEcoPlayer ecoPlayer = plugin().economy().player(player);

        move(player, ecoPlayer, ecoPlayer.savings(), ecoPlayer.checking(), amount,
            "<red>You do not have enough coins in your savings account.",
            "<green>Moved <amount> coins out of your savings account into checking.");
    }

    private void move(final Player player, final IEcoPlayer ecoPlayer, final IAccount from, final IAccount to,
                      final long amount, final String insufficientFundsMessage, final String successMessage)
    {
        final TransferResult result = plugin().economy().transfer(from, to, amount, 0);
        if (!result.succeeded())
        {
            msg(player, result.status() == TStatus.INSUFFICIENT_FUNDS ? insufficientFundsMessage : result.status().message());
            return;
        }

        msg(player, String.format("%s <gray>Wallet <yellow><wallet><gray>, checking <yellow><checking><gray>, savings <yellow><savings><gray>.", successMessage),
            Formatter.number("amount", amount),
            balances(ecoPlayer));
    }

    /**
     * One line per loan: what is left of what is owed, and either what is overdue right now or how
     * long until the next installment.
     */
    private void describeLoan(final Player player, final ILoan loan)
    {
        final long secondsUntilNext = Math.max(0, loan.nextDueAt() - Instant.now().getEpochSecond());
        final String timing = loan.isOverdue()
            ? "<red><overdue> coins overdue, deposit to checking to cover it."
            : String.format("<gray>Next installment in %dd %dh.", secondsUntilNext / 86_400, secondsUntilNext % 86_400 / 3_600);

        final String fees = loan.fees() > 0 ? ", <red><fees><gold> of it late fees" : "";

        msg(player, String.format("<gold>Loan from <bank>: <yellow><remaining><gold> coins left%s. %s", fees, timing),
            Placeholder.unparsed("bank", loan.lender().name()),
            Formatter.number("remaining", loan.remaining()),
            Formatter.number("fees", loan.fees()),
            Formatter.number("overdue", loan.amountDue()));
    }

    private TagResolver balances(final IEcoPlayer ecoPlayer)
    {
        return TagResolver.resolver(
            Formatter.number("wallet", ecoPlayer.wallet().balance()),
            Formatter.number("checking", ecoPlayer.checking().balance()),
            Formatter.number("savings", ecoPlayer.savings().balance()));
    }
}
