package me.totalfreedom.api.economy;

public enum TStatus
{
    SUCCESS("<green>Done."),
    /** The amount was zero or negative, or the tax was negative or larger than the amount. */
    INVALID_AMOUNT("<red>The amount must be greater than zero."),
    INSUFFICIENT_FUNDS("<red>There are not enough coins to do that."),
    /** Completing the transaction would push a balance past {@link Long#MAX_VALUE}. */
    BALANCE_LIMIT("<red>That would push a balance past the most a balance can hold."),
    /** The bank has already minted as many coins as it is allowed to in the current window. */
    MINT_LIMIT("<red>The bank has reached its mint limit."),
    /** The two accounts are not allowed to exchange coins. A savings account only deals with its owner's checking account. */
    NOT_PERMITTED("<red>Coins cannot be moved between those accounts."),
    /** The borrower still owes on a loan, and a player can only have one loan at a time. */
    ACTIVE_LOAN("<red>That player still has a loan to pay off, and only one loan is allowed at a time.");

    private final String message;

    TStatus(final String message)
    {
        this.message = message;
    }

    /**
     * @return A general MiniMessage line a command can show when it has nothing more specific to say.
     */
    public String message()
    {
        return message;
    }
}
