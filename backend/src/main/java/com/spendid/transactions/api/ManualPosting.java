package com.spendid.transactions.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

public record ManualPosting(@NotNull Kind kind, @NotNull UUID accountId, @NotNull LocalDate effectiveDate,
		@NotNull @Pattern(regexp = "INR") String currency, @NotNull JsonNode amount,
		@Nullable String description, @Nullable UUID payeeId, @NotEmpty List<@NotNull @Valid Split> splits) {
	public enum Kind { INCOME, EXPENSE }
	public record Split(@Nullable UUID categoryId, @NotNull JsonNode amount) {}
}
