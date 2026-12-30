package me.totalfreedom.api.economy;

import java.util.Optional;

/**
 * What happened when a bank was asked to lend. The loan is only present when the status is
 * {@link TStatus#SUCCESS}; on any other status nothing was paid out.
 */
public record LoanResult(TStatus status, Optional<ILoan> loan)
{
    public boolean succeeded()
    {
        return status == TStatus.SUCCESS;
    }
}
