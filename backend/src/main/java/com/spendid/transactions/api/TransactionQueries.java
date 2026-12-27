package com.spendid.transactions.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

public interface TransactionQueries {
	enum Kind { OPENING, INCOME, EXPENSE, TRANSFER, REFUND, REVERSAL, EVENT_EXPENSE, EVENT_SETTLEMENT, LOAN_ORIGINATION, LOAN_REPAYMENT }

	record Scope(@Nullable LocalDate from, @Nullable LocalDate to, @Nullable UUID asset) {}

	record Line(String ledgerKind, @Nullable UUID accountId, @Nullable UUID categoryId,
			String debit, String credit) {}

	record Entry(UUID id, Kind kind, LocalDate effectiveDate, Instant recordedAt, String description,
			String currency, String amount, @Nullable UUID payeeId, @Nullable UUID refundOf,
			@Nullable UUID reversalOf, @Nullable UUID reversedBy, @Nullable UUID replaces,
			@Nullable UUID replacedBy, List<Line> lines) {}

	record History(List<Entry> items, boolean hasMore) {}

	record CashFlow(String currency, String inflow, String outflow, String netCashFlow,
			String income, String expenses, String refunds, String transfersIn, String transfersOut,
			String eventPayments, String eventExpenseShare, String eventContributions, String eventCollections,
			String loanPrincipalIn, String loanPrincipalOut, String interestReceived, String interestPaid) {}

	History history(Scope scope, Map<UUID, UUID> accountIds, @Nullable UUID id, @Nullable Kind kind,
			@Nullable UUID category, @Nullable UUID payee, int limit, int offset);

	CashFlow cashFlow(Scope scope);
}
