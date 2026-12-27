package com.spendid.lending;

import java.time.LocalDate;
import java.util.UUID;

import com.spendid.transactions.api.LoanLedger.Direction;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class LoanModels {
	private LoanModels() {}

	record Create(@NotNull Direction direction, @NotNull UUID accountId, @NotNull LocalDate issueDate,
			@NotNull @Pattern(regexp = "INR") String currency, @NotNull JsonNode principal,
			@Nullable UUID partyId, @Nullable @Size(max = 150) String counterpartyName) {}

	record Repay(@NotNull UUID accountId, @NotNull LocalDate repaymentDate,
			@NotNull @Pattern(regexp = "INR") String currency,
			@NotNull JsonNode principal, @NotNull JsonNode interest) {}
}
