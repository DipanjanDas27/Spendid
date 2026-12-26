package com.spendid.transactions.api;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** A withdrawal uses a bank source and a tracked cash destination. */
public record Transfer(@NotNull UUID sourceAccountId, @NotNull UUID destinationAccountId,
		@NotNull LocalDate effectiveDate, @NotNull @Pattern(regexp = "INR") String currency,
		@NotNull JsonNode amount, @Nullable String description) {}
