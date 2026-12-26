package com.spendid.transactions.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** All operations use the authenticated owner. Writes join the account creation transaction. */
public interface AccountLedger {
	enum Asset { BANK, CASH }

	UUID createAsset(Asset kind);

	void postOpening(UUID account, UUID asset, LocalDate date, BigDecimal amount, UUID key, byte[] fingerprint);

	Map<UUID, BigDecimal> balances();
}
