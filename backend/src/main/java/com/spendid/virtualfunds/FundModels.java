package com.spendid.virtualfunds;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class FundModels {
	private FundModels() {}

	record Create(@NotBlank @Size(max = 150) String name, @NotNull @Pattern(regexp = "INR") String currency,
			@Nullable JsonNode target) {}

	enum Action { ALLOCATE, RELEASE, REALLOCATE }

	record Move(@NotNull Action action, @NotNull UUID fundId, @Nullable UUID destinationId,
			@NotNull @Pattern(regexp = "INR") String currency, @NotNull JsonNode amount, @Nullable String notes) {}

	record Fund(UUID id, String name, String allocated, @Nullable String target, @Nullable String remainingToTarget) {}

	record Pool(String currency, String cashBalance, String allocated, String unallocated, String shortfall,
			List<Fund> funds) {}

	record Movement(UUID operationId, UUID fundId, String type, String currency, String amount,
			LocalDate effectiveDate, Instant recordedAt, @Nullable String notes) {}
}
