package me.totalfreedom.totalfreedommod.sql.adapter.generic;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import reactor.core.publisher.Mono;

import me.totalfreedom.totalfreedommod.eco.EcoBankData;
import me.totalfreedom.totalfreedommod.eco.EcoPlayerData;
import me.totalfreedom.totalfreedommod.eco.LoanData;
import me.totalfreedom.totalfreedommod.sql.StatementHandler;
import me.totalfreedom.totalfreedommod.sql.adapter.DatabaseAdapter;
import me.totalfreedom.totalfreedommod.sql.adapter.EconomyRepository;

/**
 * All dialect differences are resolved through the {@link DatabaseAdapter} passed in.
 */
public class GenericEconomyRepository implements EconomyRepository
{
    private final StatementHandler statementHandler;
    private final DatabaseAdapter adapter;

    private final String tblEconomy;
    private final String colUsername;
    private final String colUuid;
    private final String colWalletBalance;
    private final String colCheckingBalance;
    private final String colSavingsBalance;
    private final String colSavingsAccruedAt;
    private final String colInterestEarned;
    private final String colShopSpent;
    private final String colDonationCredit;
    private final String colUpdatedAt;
    private final String selectColumns;

    private final String tblBank;
    private final String tblLoans;
    private final String loanSelectColumns;
    private final String loanUpsertSql;
    private final String bankSelectColumns;
    private final String bankUpsertSql;

    public GenericEconomyRepository(StatementHandler statementHandler, DatabaseAdapter adapter)
    {
        this.statementHandler = statementHandler;
        this.adapter = adapter;

        this.tblEconomy = adapter.quoteIdentifier("economy_players");
        this.colUsername = adapter.quoteIdentifier("username");
        this.colUuid = adapter.quoteIdentifier("uuid");
        this.colWalletBalance = adapter.quoteIdentifier("wallet_balance");
        this.colCheckingBalance = adapter.quoteIdentifier("checking_balance");
        this.colSavingsBalance = adapter.quoteIdentifier("savings_balance");
        this.colSavingsAccruedAt = adapter.quoteIdentifier("savings_accrued_at");
        this.colInterestEarned = adapter.quoteIdentifier("interest_earned");
        this.colShopSpent = adapter.quoteIdentifier("shop_spent");
        this.colDonationCredit = adapter.quoteIdentifier("donation_credit");
        this.colUpdatedAt = adapter.quoteIdentifier("updated_at");
        this.selectColumns = String.format("%s, %s, %s, %s, %s, %s, %s, %s, %s",
                colUsername, colUuid, colWalletBalance, colCheckingBalance, colSavingsBalance, colSavingsAccruedAt,
                colInterestEarned, colShopSpent, colDonationCredit);

        this.tblBank = adapter.quoteIdentifier("economy_bank");
        final String colBankId = adapter.quoteIdentifier("id");
        final String colBankName = adapter.quoteIdentifier("name");
        final String colBankReserve = adapter.quoteIdentifier("checking_balance"); // a bank's reserve lives in the column that used to be its checking balance
        final String colBankSavings = adapter.quoteIdentifier("savings_balance"); // no longer used, kept at 0 for databases that already have it
        final String colBankApy = adapter.quoteIdentifier("apy_bps");
        final String colBankMintStart = adapter.quoteIdentifier("mint_window_start");
        final String colBankMinted = adapter.quoteIdentifier("minted_in_window");
        final String colBankPreviousApy = adapter.quoteIdentifier("previous_apy_bps");
        final String colBankApyChangedAt = adapter.quoteIdentifier("apy_changed_at");
        final String colBankUpdatedAt = adapter.quoteIdentifier("updated_at");

        this.bankSelectColumns = String.format("%s, %s, %s, %s, %s, %s, %s, %s, %s",
                colBankId, colBankName, colBankReserve, colBankSavings, colBankApy, colBankMintStart, colBankMinted,
                colBankPreviousApy, colBankApyChangedAt);
        this.bankUpsertSql = String.format("INSERT INTO %s (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s) VALUES (?, ?, ?, 0, ?, ?, ?, ?, ?, %s) %s",
                tblBank, colBankId, colBankName, colBankReserve, colBankSavings, colBankApy, colBankMintStart,
                colBankMinted, colBankPreviousApy, colBankApyChangedAt, colBankUpdatedAt, adapter.currentTimestamp(),
                adapter.upsertClause(colBankId, colBankName, colBankReserve, colBankSavings, colBankApy,
                        colBankMintStart, colBankMinted, colBankPreviousApy, colBankApyChangedAt, colBankUpdatedAt));

        this.tblLoans = adapter.quoteIdentifier("economy_loans");
        final String colLoanId = adapter.quoteIdentifier("id");
        final String colLoanBank = adapter.quoteIdentifier("bank_id");
        final String colLoanBorrowerUuid = adapter.quoteIdentifier("borrower_uuid");
        final String colLoanBorrowerName = adapter.quoteIdentifier("borrower_name");
        final String colLoanPrincipal = adapter.quoteIdentifier("principal");
        final String colLoanRate = adapter.quoteIdentifier("interest_rate");
        final String colLoanInterval = adapter.quoteIdentifier("pay_interval");
        final String colLoanInstallments = adapter.quoteIdentifier("installments");
        final String colLoanIssuedAt = adapter.quoteIdentifier("issued_at");
        final String colLoanTotalOwed = adapter.quoteIdentifier("total_owed");
        final String colLoanPaid = adapter.quoteIdentifier("paid");
        final String colLoanFees = adapter.quoteIdentifier("fees");
        final String colLoanPenalized = adapter.quoteIdentifier("penalized_installments");
        final String colLoanUpdatedAt = adapter.quoteIdentifier("updated_at");

        this.loanSelectColumns = String.join(", ", colLoanId, colLoanBank, colLoanBorrowerUuid, colLoanBorrowerName,
                colLoanPrincipal, colLoanRate, colLoanInterval, colLoanInstallments, colLoanIssuedAt,
                colLoanTotalOwed, colLoanPaid, colLoanFees, colLoanPenalized);
        this.loanUpsertSql = String.format("INSERT INTO %s (%s, %s) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, %s) %s",
                tblLoans, loanSelectColumns, colLoanUpdatedAt, adapter.currentTimestamp(),
                adapter.upsertClause(colLoanId, colLoanPaid, colLoanFees, colLoanPenalized, colLoanUpdatedAt));
    }

    @Override
    public void insert(final EcoPlayerData data) throws SQLException
    {
        String sql = String.format("INSERT INTO %s (%s, %s) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, %s)",
                tblEconomy, selectColumns, colUpdatedAt, adapter.currentTimestamp());

        statementHandler.executeUpdate(sql,
                data.username(),
                data.uuid().toString(),
                data.walletBalance(),
                data.checkingBalance(),
                data.savingsBalance(),
                data.savingsAccruedAt(),
                data.interestEarned(),
                data.shopSpent(),
                data.donationCredit());
    }

    @Override
    public Optional<EcoPlayerData> findByUsername(final String username) throws SQLException
    {
        String sql = String.format("SELECT %s FROM %s WHERE %s", selectColumns, tblEconomy,
                                   adapter.caseInsensitiveEquals(colUsername, "?"));
        try (PreparedStatement stmt = statementHandler.prepareStatement(sql, username);
             ResultSet rs = stmt.executeQuery())
        {
            return rs.next() ? Optional.of(loadFromRow(rs)) : Optional.empty();
        }
    }

    @Override
    public List<EcoPlayerData> findWalletBalancePage(final int limit, final long offset) throws SQLException
    {
        if (limit <= 0 || offset < 0)
            return List.of();

        final String sql = String.format("SELECT %s FROM %s WHERE %s > 0 ORDER BY %s DESC, %s ASC LIMIT ? OFFSET ?",
                selectColumns, tblEconomy, colWalletBalance, colWalletBalance, colUsername);
        final List<EcoPlayerData> players = new ArrayList<>(limit);
        try (PreparedStatement stmt = statementHandler.prepareStatement(sql, limit, offset);
             ResultSet rs = stmt.executeQuery())
        {
            while (rs.next())
                players.add(loadFromRow(rs));
        }

        return players;
    }

    @Override
    public boolean exists(final String username) throws SQLException
    {
        String sql = String.format("SELECT COUNT(*) FROM %s WHERE %s", tblEconomy,
                                   adapter.caseInsensitiveEquals(colUsername, "?"));
        try (PreparedStatement stmt = statementHandler.prepareStatement(sql, username);
             ResultSet rs = stmt.executeQuery())
        {
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    @Override
    public boolean update(final EcoPlayerData data) throws SQLException
    {
        String sql = String.format("UPDATE %s SET %s = ?, %s = ?, %s = ?, %s = ?, %s = ?, %s = ?, %s = ?, %s = %s WHERE %s",
                tblEconomy, colWalletBalance, colCheckingBalance, colSavingsBalance, colSavingsAccruedAt,
                colInterestEarned, colShopSpent, colDonationCredit,
                colUpdatedAt, adapter.currentTimestamp(), adapter.caseInsensitiveEquals(colUsername, "?"));

        return statementHandler.executeUpdate(sql,
                data.walletBalance(),
                data.checkingBalance(),
                data.savingsBalance(),
                data.savingsAccruedAt(),
                data.interestEarned(),
                data.shopSpent(),
                data.donationCredit(),
                data.username()) > 0;
    }

    @Override
    public void saveOrUpdate(final EcoPlayerData data) throws SQLException
    {
        if (exists(data.username()))
        {
            update(data);
        }
        else
        {
            insert(data);
        }
    }

    @Override
    public boolean delete(final String username) throws SQLException
    {
        String sql = String.format("DELETE FROM %s WHERE %s", tblEconomy,
                                   adapter.caseInsensitiveEquals(colUsername, "?"));
        return statementHandler.executeUpdate(sql, username) > 0;
    }

    @Override
    public void deleteAllSync() throws SQLException
    {
        statementHandler.executeUpdate(String.format("DELETE FROM %s", tblEconomy));
    }

    @Override
    public Map<String, EcoPlayerData> loadAll() throws SQLException
    {
        Map<String, EcoPlayerData> players = new HashMap<>();

        String sql = String.format("SELECT %s FROM %s", selectColumns, tblEconomy);
        try (ResultSet rs = statementHandler.executeQuery(sql))
        {
            while (rs.next())
            {
                EcoPlayerData data = loadFromRow(rs);
                players.put(data.username(), data);
            }
        }

        return players;
    }

    @Override
    public Mono<Map<String, EcoPlayerData>> loadAllAsync()
    {
        return statementHandler.supplyMono(this::loadAll);
    }

    @Override
    public Mono<Void> save(final EcoPlayerData data)
    {
        return statementHandler.runMono(() -> saveOrUpdate(data));
    }

    @Override
    public Mono<Boolean> deleteAsync(final String username)
    {
        return statementHandler.supplyMono(() -> delete(username));
    }

    @Override
    public Mono<Void> deleteAll()
    {
        return statementHandler.runMono(this::deleteAllSync);
    }

    @Override
    public List<EcoBankData> loadAllBanks() throws SQLException
    {
        final List<EcoBankData> banks = new ArrayList<>();

        final String sql = String.format("SELECT %s FROM %s", bankSelectColumns, tblBank);
        try (ResultSet rs = statementHandler.executeQuery(sql))
        {
            while (rs.next())
            {
                final String name = rs.getString("name");
                banks.add(new EcoBankData(rs.getString("id"),
                        name == null ? "" : name,
                        rs.getLong("checking_balance") + rs.getLong("savings_balance"), // a savings balance is left over from before banks only had a reserve, so it folds into it
                        rs.getInt("apy_bps"),
                        rs.getLong("mint_window_start"),
                        rs.getLong("minted_in_window"),
                        rs.getInt("previous_apy_bps"),
                        rs.getLong("apy_changed_at")));
            }
        }

        return banks;
    }

    @Override
    public void saveBank(final EcoBankData data) throws SQLException
    {
        statementHandler.executeUpdate(bankUpsertSql,
                data.id(),
                data.name(),
                data.reserve(),
                data.apyBasisPoints(),
                data.mintWindowStart(),
                data.mintedInWindow(),
                data.previousApyBasisPoints(),
                data.apyChangedAt());
    }

    @Override
    public Mono<Void> saveBankAsync(final EcoBankData data)
    {
        return statementHandler.runMono(() -> saveBank(data));
    }

    @Override
    public List<LoanData> loadActiveLoans() throws SQLException
    {
        final List<LoanData> loans = new ArrayList<>();

        final String sql = String.format("SELECT %s FROM %s WHERE %s < %s + %s", loanSelectColumns, tblLoans,
                adapter.quoteIdentifier("paid"), adapter.quoteIdentifier("total_owed"), adapter.quoteIdentifier("fees"));
        try (ResultSet rs = statementHandler.executeQuery(sql))
        {
            while (rs.next())
            {
                loans.add(new LoanData(rs.getString("id"),
                        rs.getString("bank_id"),
                        rs.getString("borrower_uuid"),
                        rs.getString("borrower_name"),
                        rs.getLong("principal"),
                        rs.getInt("interest_rate"),
                        rs.getString("pay_interval"),
                        rs.getInt("installments"),
                        rs.getLong("issued_at"),
                        rs.getLong("total_owed"),
                        rs.getLong("paid"),
                        rs.getLong("fees"),
                        rs.getInt("penalized_installments")));
            }
        }

        return loans;
    }

    @Override
    public void saveLoan(final LoanData data) throws SQLException
    {
        statementHandler.executeUpdate(loanUpsertSql,
                data.id(),
                data.bankId(),
                data.borrowerUuid(),
                data.borrowerName(),
                data.principal(),
                data.interestRate(),
                data.interval(),
                data.installments(),
                data.issuedAt(),
                data.totalOwed(),
                data.paid(),
                data.fees(),
                data.penalizedInstallments());
    }

    @Override
    public Mono<Void> saveLoanAsync(final LoanData data)
    {
        return statementHandler.runMono(() -> saveLoan(data));
    }

    private EcoPlayerData loadFromRow(final ResultSet rs) throws SQLException
    {
        return new EcoPlayerData(
                rs.getString("username"),
                UUID.fromString(rs.getString("uuid")),
                rs.getLong("wallet_balance"),
                rs.getLong("checking_balance"),
                rs.getLong("savings_balance"),
                rs.getLong("savings_accrued_at"),
                rs.getLong("interest_earned"),
                rs.getLong("shop_spent"),
                rs.getLong("donation_credit"));
    }
}
