package me.totalfreedom.totalfreedommod.cmd;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;
import me.totalfreedom.api.cmd.annotation.Cooldown;
import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.util.FLog;

@Command(name = "coinflip", description = "Wager coins on a coin flip.", usage = "/coinflip <heads|tails> <amount>")
public class Command_coinflip extends TFCommand
{
    @Callback
    @Cooldown(value = 2, message = "Please wait {remaining}s before flipping again.")
    public void coinflip(Player player, String guess, int amount)
    {
        final String normalizedGuess = guess.toLowerCase(Locale.ROOT);
        if (!normalizedGuess.equals("heads") && !normalizedGuess.equals("tails"))
        {
            msg(player, "<red>Choose either heads or tails.");
            return;
        }

        final int configuredMaximumBet = ConfigEntry.COINFLIP_MAX_BET.getInteger(50);
        if (configuredMaximumBet <= 0)
        {
            msg(player, "<red>Coin flips are currently disabled.");
            return;
        }

        final int maximumBet = Math.min(configuredMaximumBet, Integer.MAX_VALUE / 2);
        if (amount <= 0 || amount > maximumBet)
        {
            msg(player, "<red>You can wager between 1 and <amount> coins.",
                    Formatter.number("amount", maximumBet));
            return;
        }

        final IEcoPlayer ecoPlayer = plugin().economy().player(player);
        if (ecoPlayer.wallet().balance() < amount)
        {
            msg(player, "<red>You do not have enough coins in your wallet.");
            return;
        }

        final var house = plugin().economy().serverBank().reserve();
        if (house.balance() < amount)
        {
            msg(player, "<red>The bank cannot cover a win of that size right now, so the flip was not played. Try a smaller wager.");
            return;
        }

        final var wager = plugin().economy().transfer(ecoPlayer.wallet(), house, amount, 0);
        if (wager.status() != TStatus.SUCCESS)
        {
            msg(player, "<red>Your wager could not be placed.");
            return;
        }

        final String result = ThreadLocalRandom.current().nextBoolean() ? "heads" : "tails";
        if (normalizedGuess.equals(result))
        {
            final var payout = plugin().economy().transfer(house, ecoPlayer.wallet(), amount * 2L, 0);
            if (payout.status() != TStatus.SUCCESS)
            {
                final var refund = plugin().economy().transfer(house, ecoPlayer.wallet(), amount, 0);
                if (refund.status() != TStatus.SUCCESS)
                {
                    FLog.error("Could not refund {} coins to {} after a failed coinflip payout",
                            amount, player.getName());
                    msg(player, "<red>The payout failed and your wager could not be refunded. Please contact staff.");
                    return;
                }

                msg(player, "<red>The house could not complete your payout. Your wager was refunded.");
                return;
            }

            msg(player, "<green>You guessed <guess> and the coin landed on <result>! You won <winnings> coins, including your wager. Your wallet now has <balance> coins.",
                    Placeholder.unparsed("guess", normalizedGuess),
                    Placeholder.unparsed("result", result),
                    Formatter.number("winnings", amount * 2),
                    Formatter.number("balance", ecoPlayer.wallet().balance()));
            return;
        }

        msg(player, "<red>You guessed <guess>, but the coin landed on <result>. You lost <amount> coins. Your wallet now has <balance> coins.",
                Placeholder.unparsed("guess", normalizedGuess),
                Placeholder.unparsed("result", result),
                Formatter.number("amount", amount),
                Formatter.number("balance", ecoPlayer.wallet().balance()));
    }
}
