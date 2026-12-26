package com.spendid.transactions.api;

import java.util.UUID;

public interface PostingLedger {
	void post(UUID id, UUID asset, ManualPosting request, UUID key, byte[] fingerprint);

	void transfer(UUID id, UUID source, UUID destination, Transfer request, UUID key, byte[] fingerprint);
}
