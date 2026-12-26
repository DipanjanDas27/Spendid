package com.spendid.transactions.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

public record Correction(@NotNull Action action, @NotBlank String reason,
		@Valid @Nullable ManualPosting posting, @Valid @Nullable Transfer transfer,
		@Nullable JsonNode openingBalance) {
	public enum Action { REVERSE, REPLACE }

	public boolean hasValidShape() {
		int count = (posting == null ? 0 : 1) + (transfer == null ? 0 : 1) + (openingBalance == null ? 0 : 1);
		return count == (action == Action.REVERSE ? 0 : 1);
	}
}
