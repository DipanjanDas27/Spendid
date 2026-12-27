package com.spendid.transactions.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface StatementLedger {
	/** Positive values increase the bank or cash asset. */
	record Movement(UUID id, LocalDate date, String kind, String description, String signedAmount) {}

	List<Movement> period(UUID asset, LocalDate from, LocalDate to);
	Movement lockMovement(UUID asset, UUID id);
}
