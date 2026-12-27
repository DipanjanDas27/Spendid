package com.spendid.accounts.api;

import java.time.LocalDate;
import java.util.UUID;

public interface StatementAccounts {
	LocalDate openedOn(UUID account);
	UUID statementAsset(UUID account);
}
