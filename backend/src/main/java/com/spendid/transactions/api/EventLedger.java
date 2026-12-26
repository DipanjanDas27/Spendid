package com.spendid.transactions.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

public interface EventLedger {
	record Payment(UUID id, LocalDate date, String description, BigDecimal total, BigDecimal ownerShare,
			@Nullable UUID payingAsset, @Nullable UUID categoryId) {}

	record Settlement(UUID id, LocalDate date, BigDecimal amount, UUID asset, boolean incoming) {}

	void settle(Settlement settlement, UUID key, byte[] fingerprint);
	void postEvent(Payment payment, UUID key, byte[] fingerprint);
	void reverseEvent(UUID original, UUID inverse, String reason, byte[] fingerprint);
}
