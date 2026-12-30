package me.totalfreedom.totalfreedommod.eco;

/**
 * Persisted snapshot of one bank.
 *
 * @param reserve the bank's own balance
 * @param apyBasisPoints the yearly rate its savers earn, in hundredths of a percent (500 is 5%)
 * @param mintWindowStart unix timestamp (seconds) at which the current mint window opened, or 0 if none has
 * @param mintedInWindow coins minted since {@code mintWindowStart}
 * @param previousApyBasisPoints the rate before the last change, so savers who were away for it are paid each rate for its own stretch of time
 * @param apyChangedAt unix timestamp (seconds) of the last rate change, or 0 if it has never changed
 */
public record EcoBankData(String id, String name, long reserve, int apyBasisPoints, long mintWindowStart, long mintedInWindow,
                          int previousApyBasisPoints, long apyChangedAt)
{
}
