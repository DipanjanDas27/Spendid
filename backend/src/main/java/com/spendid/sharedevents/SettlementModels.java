package com.spendid.sharedevents;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class SettlementModels {
	private SettlementModels() {}

	record AllocationInput(@NotNull UUID expenseId, @NotNull JsonNode amount) {}

	record Payment(@NotNull UUID payerId, @NotNull UUID payeeId, @Nullable UUID accountId,
			@NotNull LocalDate effectiveDate, @NotNull @Pattern(regexp = "INR") String currency,
			@NotNull JsonNode amount, @NotEmpty List<@Valid @NotNull AllocationInput> allocations) {}

	record Reversal(@NotBlank String reason) {}

	record Allocation(UUID expenseId, String amount) {}

	record Receipt(UUID id, UUID payerId, UUID payeeId, LocalDate effectiveDate, String currency, String amount,
			@Nullable UUID transactionId, @Nullable UUID reversedBy, @Nullable String reversalReason,
			List<Allocation> allocations) {}

	enum Status { NO_OBLIGATIONS, UNPAID, PARTIALLY_SETTLED, SETTLED }

	record Totals(String owed, String settled, String outstanding, Status status) {}

	record Obligation(UUID debtorId, Totals totals) {}

	record Bill(UUID expenseId, UUID creditorId, String description, LocalDate effectiveDate,
			String amount, Totals totals, List<Obligation> obligations) {}

	record Summary(String currency, String totalExpenses, Totals totals, List<Bill> expenses) {}
}
