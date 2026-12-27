package com.spendid.transactions.api;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

public interface CategorySpending {
	record Spending(String name, BigDecimal net) {}

	void lockExpenseCategory(UUID category);

	/** Each expense category includes all descendants. Totals can overlap. */
	Map<UUID, Spending> forMonth(YearMonth month);
}
