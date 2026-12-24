package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "wallet", description = "Check your wallet balance.", usage = "/wallet", aliases = {"bal", "balance"})
public class Command_wallet extends TFCommand
{
    @Callback
    public void wallet(Player player)
    {
        final int balance = plugin().economy().getEcoPlayer(player).getWalletBalance();
        msg(player, "<gold>Wallet balance: <yellow><balance> coins.",
                Formatter.number("balance", balance));
    }
}
