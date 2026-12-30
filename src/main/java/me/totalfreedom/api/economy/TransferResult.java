package me.totalfreedom.api.economy;

/**
 * What happened when {@link IEconomy#transfer(IAccount, IAccount, long, long)} (or a mint) was
 * attempted.
 * <p>
 * On failure {@code tax} is 0 and no balance changed. On success the receiver was credited
 * {@code amount - tax} and the server bank's reserve was credited {@code tax}. For a mint,
 * {@code from} and {@code to} are both the minting bank's reserve.
 */
public record TransferResult(IAccount from, IAccount to, long amount, long tax, TStatus status)
{
    public boolean succeeded()
    {
        return status == TStatus.SUCCESS;
    }
}
