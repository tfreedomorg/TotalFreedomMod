package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Permission;
import me.totalfreedom.api.cmd.annotation.Subcommand;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IAccount;
import me.totalfreedom.api.economy.IEconomy;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.ILoan;
import me.totalfreedom.api.economy.ILoan.Interval;
import me.totalfreedom.api.economy.LoanResult;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.api.economy.TransferResult;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

@Command(name = "economy",
         description = "Command for managing the Server economy",
         usage = "/economy [info <player> | pay <player> <amount> | loan <player> <amount> <interest%> <frequency> <installments> | tax <player> <percent> | mint <amount> | apy <percent>]",
         aliases = {"eco"})
@Permission(permission = "tfm.manage.economy")
public class Command_economy extends TFCommand
{
    private final IEconomy manager = plugin().economy();


    @Callback
    public void base(final CommandSender sender)
    {
        final long bankBalance = manager.banks()
                                        .stream()
                                        .map(bank -> bank.reserve().balance())
                                        .mapToLong(Long::longValue)
                                        .sum();
        final long accounts = manager.players()
                                     .stream()
                                     .map(player -> player.checking().balance() + player.savings().balance())
                                     .mapToLong(Long::longValue)
                                     .sum();
        final long wallets = manager.players()
                                    .stream()
                                    .map(player -> player.wallet().balance())
                                    .mapToLong(Long::longValue)
                                    .sum();

        msg(sender, """
                    <green>There is a total of
                    <yellow><accounts><green> coins in people's bank accounts, with
                    <yellow><wallets><green> coins in online wallets, and
                    <yellow><bank><green> coins in the banks, for a total of
                    <yellow><total><green> coins accumulated across all available wallets, accounts, and treasury.

                    <aqua>For more information, use /economy info <username> to get more information about that specific player.
                    <aqua>To pay an individual from the bank, use /economy pay <username> <amount>
                    <aqua>To loan an individual from the bank, use /economy loan <username> <amount> <interest%> <frequency> <installments>
                        <yellow>Only one loan at a time per player; each missed installment adds a late fee of <red>5%<yellow> of the loan total.
                    <aqua>To tax money, use <red>/economy tax <username> <%tax>.
                        <yellow>Note: Taxation will directly send the taxed amount from the user to the server bank.
                        <yellow>Money used through /economy pay or /economy loan will take money from the reserves. To make more money,
                        <yellow>use <red>/economy mint <amount><yellow>. A limit of 5,000 coins per day can be minted.

                    <aqua>Savers earn <yellow><apy>%<aqua> APY, paid from the bank's reserve. Change it with <red>/economy apy <percent><aqua>.

                    <aqua>More features will be added in time.
                    """,
            Formatter.number("apy", manager.serverBank().apyBasisPoints() / 100.0),
            Formatter.number("accounts", accounts),
            Formatter.number("wallets", wallets),
            Formatter.number("bank", bankBalance),
            Formatter.number("total", accounts + wallets + bankBalance));
    }

    @Callback
    @Subcommand("info")
    public void info(final CommandSender sender, final Player target)
    {
        final IEcoPlayer ecoPlayer = manager.player(target);

        msg(sender, "<gold><player><green> has <yellow><wallet><green> coins in their wallet, <yellow><checking><green> in checking, and <yellow><savings><green> in savings.",
            Placeholder.unparsed("player", target.getName()),
            Formatter.number("wallet", ecoPlayer.wallet().balance()),
            Formatter.number("checking", ecoPlayer.checking().balance()),
            Formatter.number("savings", ecoPlayer.savings().balance()));
    }

    @Callback
    @Subcommand("pay")
    public void pay(final CommandSender sender, final Player target, final long amount)
    {
        final IEcoPlayer recipient = manager.player(target);

        final var payment = manager.transfer(manager.serverBank().reserve(), recipient.wallet(), amount, 0);
        if (failed(sender, payment.status(), "<red>The bank does not have enough coins to pay that."))
            return;

        adminAction(sender, "<red>Paying <amount> coins from the bank to <player>",
            Formatter.number("amount", amount),
            Placeholder.unparsed("player", target.getName()));
        msg(target, "<green>The bank paid you <amount> coins. Your wallet now has <balance> coins.",
            Formatter.number("amount", amount),
            Formatter.number("balance", recipient.wallet().balance()));
    }

    @Callback
    @Subcommand("loan")
    public void loan(final CommandSender sender, final Player target, final long amount, final int interestRate,
                     final Interval frequency, final int installments)
    {
        if (interestRate < 0 || interestRate > ILoan.MAXIMUM_INTEREST_RATE)
        {
            msg(sender, "<red>The interest rate must be between 0 and <max> percent.",
                Formatter.number("max", ILoan.MAXIMUM_INTEREST_RATE));
            return;
        }

        if (installments < 1 || installments > ILoan.MAXIMUM_INSTALLMENTS)
        {
            msg(sender, "<red>A loan must have between 1 and <max> installments.",
                Formatter.number("max", ILoan.MAXIMUM_INSTALLMENTS));
            return;
        }

        final IEcoPlayer borrower = manager.player(target);

        final LoanResult result = manager.serverBank().lend(borrower, amount, interestRate, frequency, installments);
        if (failed(sender, result.status(), "<red>The Bank is not offering a loan of this size at this time."))
            return;

        final ILoan loan = result.loan().orElseThrow();
        final TagResolver terms = TagResolver.resolver(
            Placeholder.unparsed("player", target.getName()),
            Formatter.number("amount", amount),
            Formatter.number("interest", interestRate),
            Formatter.number("total", loan.totalOwed()),
            Formatter.number("installments", installments),
            Formatter.number("fee", ILoan.OVERDUE_FEE_PERCENT),
            Placeholder.unparsed("frequency", frequency.name().toLowerCase()));

        adminAction(sender, "<red>Loaning <amount> coins from the bank to <player>, <total> coins to be repaid in <installments> <frequency> installments", terms);
        msg(target, "<green>The bank loaned <amount> coins to your checking account. You owe <total> coins (<interest>% interest), collected from your checking account in <installments> <frequency> installments. Keep it funded: every missed installment adds a late fee of <fee>% of the total.", terms);
    }

    @Callback
    @Subcommand("tax")
    public void tax(final CommandSender sender, final Player target, final int percent)
    {
        if (percent < 1 || percent > 100)
        {
            msg(sender, "<red>The tax must be between 1 and 100 percent.");
            return;
        }

        final IEcoPlayer taxed = manager.player(target);
        final Tax fromWallet = collectTax(taxed.wallet(), percent);
        final Tax fromChecking = collectTax(taxed.checking(), percent);
        final long covered = fromWallet.covered() + fromChecking.covered();
        final long total = fromWallet.taken() + fromChecking.taken() + covered;

        if (total == 0)
        {
            msg(sender, "<red><player> has no coins in their wallet or checking to tax.",
                Placeholder.unparsed("player", target.getName()));
            return;
        }

        adminAction(sender, "<red>Taxing <player> <percent>% of their wallet and checking (<amount> coins)",
            Placeholder.unparsed("player", target.getName()),
            Formatter.number("percent", percent),
            Formatter.number("amount", total));
        msg(target, "<red>You were taxed <wallet> coins from your wallet and <checking> coins from your checking account.",
            Formatter.number("wallet", fromWallet.taken()),
            Formatter.number("checking", fromChecking.taken()));

        if (covered == 0)
            return;

        msg(target, "<green>Your donations covered <covered> coins of that tax.", Formatter.number("covered", covered));
        msg(sender, "<gray>Donations covered <covered> of those coins.", Formatter.number("covered", covered));
    }

    @Callback
    @Subcommand("mint")
    public void mint(final CommandSender sender, final long amount)
    {
        final IBank bank = manager.serverBank();

        final var minted = bank.mint(amount);
        if (minted.status() == TStatus.MINT_LIMIT)
        {
            msg(sender, "<red>The bank can only mint <remaining> more coins right now.",
                Formatter.number("remaining", bank.mintRemaining()));
            return;
        }

        if (failed(sender, minted.status(), "<red>Minting failed."))
            return;

        adminAction(sender, "<red>Minting <amount> coins into the bank (<remaining> left to mint)",
            Formatter.number("amount", amount),
            Formatter.number("remaining", bank.mintRemaining()));
    }

    @Callback
    @Subcommand("apy")
    public void apy(final CommandSender sender, final double percent)
    {
        final long basisPoints = Math.round(percent * 100);
        if (basisPoints < 0 || basisPoints > IBank.MAXIMUM_APY_BASIS_POINTS)
        {
            msg(sender, "<red>The APY must be between 0 and <maximum> percent.",
                Formatter.number("maximum", IBank.MAXIMUM_APY_BASIS_POINTS / 100));
            return;
        }

        manager.serverBank().setApyBasisPoints((int) basisPoints);
        adminAction(sender, "<red>Setting the server bank's savings APY to <apy>%",
            Formatter.number("apy", basisPoints / 100.0));
    }

    /**
     * Taxes {@code percent} of {@code account}'s balance.
     *
     * @return What was paid, which is nothing if the account was too small to owe a whole coin or the transfer failed.
     */
    private Tax collectTax(final IAccount account, final int percent)
    {
        final long balance = account.balance();
        final long owed = balance / 100 * percent + balance % 100 * percent / 100;
        if (owed == 0)
            return new Tax(0, 0);

        final TransferResult result = manager.collectTax(account, owed);
        if (!result.succeeded())
            return new Tax(0, 0);

        return new Tax(result.amount(), owed - result.amount());
    }

    /**
     * Tells {@code sender} why a transaction did not go through.
     *
     * @return {@code true} if the transaction failed (and the sender was told), so callers can just return
     */
    private boolean failed(final CommandSender sender, final TStatus status, final String insufficientFundsMessage)
    {
        if (status == TStatus.SUCCESS)
            return false;

        msg(sender, status == TStatus.INSUFFICIENT_FUNDS ? insufficientFundsMessage : status.message());
        return true;
    }

    /**
     * @param taken coins that left the account
     * @param covered coins of the tax that donations paid instead
     */
    private record Tax(long taken, long covered) {}
}
