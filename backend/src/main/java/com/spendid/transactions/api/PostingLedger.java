package com.spendid.transactions.api;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

public interface PostingLedger {
	void reverse(UUID original, UUID inverse, UUID result, Correction request, UUID key, byte[] fingerprint);

	void post(UUID id, UUID asset, ManualPosting request, UUID key, byte[] fingerprint, @Nullable UUID replaces);

	void transfer(UUID id, UUID source, UUID destination, Transfer request, UUID key, byte[] fingerprint, @Nullable UUID replaces);

	void lockExpense(UUID expense);

	void refund(UUID id, UUID asset, Refund request, UUID key, byte[] fingerprint, @Nullable UUID replaces);
}
