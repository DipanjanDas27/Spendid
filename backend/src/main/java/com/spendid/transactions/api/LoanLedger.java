package com.spendid.transactions.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public interface LoanLedger {
	enum Direction { LENT, BORROWED }

	record Movement(UUID id, Direction direction, boolean repayment, UUID asset, LocalDate date,
			BigDecimal principal, BigDecimal interest) {}

	void postLoan(Movement movement, UUID key, byte[] fingerprint);
}
