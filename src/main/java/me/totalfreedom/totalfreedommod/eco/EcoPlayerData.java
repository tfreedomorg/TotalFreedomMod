package me.totalfreedom.totalfreedommod.eco;

import java.util.UUID;

/**
 * Persisted snapshot of one player's economy balances and lifetime totals.
 *
 * @param savingsAccruedAt unix timestamp (seconds) up to which savings interest has been paid, or 0 if it never has
 * @param interestEarned every coin of savings interest the player has ever been paid
 * @param shopSpent every coin the player has spent in the shop, less what was refunded
 * @param donationCredit coins donated to the server bank that have not yet paid for a tax
 */
public record EcoPlayerData(String username, UUID uuid, long walletBalance, long checkingBalance, long savingsBalance,
                            long savingsAccruedAt, long interestEarned, long shopSpent,
                            long donationCredit)
{
}
