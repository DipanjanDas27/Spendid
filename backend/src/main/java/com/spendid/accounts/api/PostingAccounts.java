package com.spendid.accounts.api;

import java.time.LocalDate;
import java.util.UUID;

public interface PostingAccounts {
	/** Lock an active owner account and return its ledger asset for the posting date. */
	UUID lockAsset(UUID account, LocalDate date);
}
