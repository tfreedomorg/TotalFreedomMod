package me.totalfreedom.totalfreedommod.eco;

/**
 * Persisted snapshot of one loan. Everything but {@code paid} is fixed when the loan is issued.
 */
public record LoanData(String id, String bankId, String borrowerUuid, String borrowerName, long principal,
                       int interestRate, String interval, int installments, long issuedAt, long totalOwed, long paid,
                       long fees, int penalizedInstallments)
{
}
