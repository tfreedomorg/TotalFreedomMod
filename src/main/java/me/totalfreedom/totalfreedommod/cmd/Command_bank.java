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
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;

@Command(name = "bank",
         description = "Manage your wallet, checking account and savings account.",
         usage = "/bank [deposit <amount> | withdraw <amount> | save <amount> | unsave <amount> | repay <amount> | donate <amount> | loan]")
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
                    <aqua>/bank loan <gray>shows the details of your loan
                    <aqua>/bank repay <amount> <gray>pays your loan back from checking
                    <aqua>/bank donate <amount> <gray>gives coins from checking to the bank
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

    @Callback
    @Subcommand("repay")
    public void repay(final Player player, final long amount)
    {
        final IEcoPlayer ecoPlayer = plugin().economy().player(player);

        final Optional<ILoan> loan = plugin().economy().loans(ecoPlayer)
                                             .stream()
                                             .findFirst();
        if (loan.isEmpty())
        {
            msg(player, "<red>You do not have a loan to pay back.");
            return;
        }

        final TransferResult result = plugin().economy().repay(loan.get(), amount);
        if (!result.succeeded())
        {
            msg(player, result.status() == TStatus.INSUFFICIENT_FUNDS
                ? "<red>You do not have enough coins in your checking account. Use /bank deposit to move coins in from your wallet."
                : result.status().message());
            return;
        }

        final long remaining = loan.get().remaining();
        msg(player, remaining > 0
                ? "<green>Paid <amount> coins toward your loan. <remaining> coins left to pay."
                : "<green>Paid <amount> coins and cleared your loan. You are debt free.",
            Formatter.number("amount", result.amount()),
            Formatter.number("remaining", remaining));
    }

    @Callback
    @Subcommand("donate")
    public void donate(final Player player, final long amount)
    {
        final TransferResult result = plugin().economy().donate(plugin().economy().player(player), amount);
        if (!result.succeeded())
        {
            msg(player, result.status() == TStatus.INSUFFICIENT_FUNDS
                ? "<red>You do not have enough coins in your checking account. Use /bank deposit to move coins in from your wallet."
                : result.status().message());
            return;
        }

        msg(player, "<green>Thank you for donating <amount> coins to the bank.", Formatter.number("amount", amount));
    }

    @Callback
    @Subcommand("loan")
    public void loan(final Player player)
    {
        final Collection<ILoan> loans = plugin().economy().loans(plugin().economy().player(player));
        if (loans.isEmpty())
        {
            msg(player, "<gray>You do not have a loan.");
            return;
        }

        loans.forEach(loan -> detailLoan(player, loan));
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
     * The terms of a loan and how far along it is.
     */
    private void detailLoan(final Player player, final ILoan loan)
    {
        msg(player, """
                    <gold>Your loan from <bank>
                    <yellow>Borrowed: <green><principal> coins <gray>at <interest>% interest
                    <yellow>Total to repay: <green><total> coins <gray>in <installments> <frequency> installments
                    <yellow>Paid so far: <green><paid> coins
                    <yellow>Late fees charged: <green><fees> coins
                    <yellow>Left to pay: <green><remaining> coins <gray>(late fees included)
                    """,
            Placeholder.unparsed("bank", loan.lender().name()),
            Placeholder.unparsed("frequency", loan.interval().name().toLowerCase(Locale.ROOT)),
            Formatter.number("principal", loan.principal()),
            Formatter.number("interest", loan.interestRate()),
            Formatter.number("total", loan.totalOwed()),
            Formatter.number("installments", loan.installments()),
            Formatter.number("paid", loan.paid()),
            Formatter.number("fees", loan.fees()),
            Formatter.number("remaining", loan.remaining()));

        msg(player, dueStatus(loan), Formatter.number("overdue", loan.amountDue()));
    }

    /**
     * One line per loan: what is left of what is owed, and either what is overdue right now or how
     * long until the next installment.
     */
    private void describeLoan(final Player player, final ILoan loan)
    {
        final String fees = loan.fees() > 0 ? ", <red><fees><gold> of it late fees" : "";

        msg(player, String.format("<gold>Loan from <bank>: <yellow><remaining><gold> coins left%s. %s", fees, dueStatus(loan)),
            Placeholder.unparsed("bank", loan.lender().name()),
            Formatter.number("remaining", loan.remaining()),
            Formatter.number("fees", loan.fees()),
            Formatter.number("overdue", loan.amountDue()));
    }

    /**
     * @return What is overdue right now, which needs an {@code <overdue>} placeholder, or else how long
     * until the next installment.
     */
    private String dueStatus(final ILoan loan)
    {
        if (loan.isOverdue())
            return "<red><overdue> coins overdue, deposit to checking to cover it.";

        final long secondsUntilNext = Math.max(0, loan.nextDueAt() - Instant.now().getEpochSecond());

        return String.format("<gray>Next installment in %dd %dh.", secondsUntilNext / 86_400, secondsUntilNext % 86_400 / 3_600);
    }

    private TagResolver balances(final IEcoPlayer ecoPlayer)
    {
        return TagResolver.resolver(
            Formatter.number("wallet", ecoPlayer.wallet().balance()),
            Formatter.number("checking", ecoPlayer.checking().balance()),
            Formatter.number("savings", ecoPlayer.savings().balance()));
    }
}
