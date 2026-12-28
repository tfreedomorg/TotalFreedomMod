package me.totalfreedom.api.economy;

import java.util.Optional;
import java.util.UUID;

import org.bukkit.entity.Player;

public interface IEcoPlayer extends IAccountOwner
{
    /** The player's Minecraft UUID */
    UUID uuid();

    /** The coins the player carries. */
    IAccount wallet();

    /** The player's everyday balance at the server bank. */
    IAccount checking();

    /** The player's interest-earning balance at the server bank. */
    IAccount savings();

    /** Every coin of savings interest this player has ever been paid. */
    long interestEarned();

    /** Every coin this player has spent in the shop, less anything refunded. */
    long shopSpent();

    /** An {@link Optional} containing the Bukkit {@link Player} object, if they're online */
    Optional<Player> bukkit();
}
