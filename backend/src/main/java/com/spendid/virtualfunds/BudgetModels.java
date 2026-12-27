package com.spendid.virtualfunds;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

final class BudgetModels {
	private BudgetModels() {}

	record SetLimit(@NotNull @Pattern(regexp = "INR") String currency, @NotNull JsonNode amount) {}

	enum Alert { NONE, AT_80_PERCENT, AT_100_PERCENT }

	record Budget(UUID id, UUID categoryId, String categoryName, String limit, String spent,
			String remaining, String overBudget, Alert alert) {}

	record Month(String month, String currency, List<Budget> budgets) {}
}
