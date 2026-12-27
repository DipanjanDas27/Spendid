package com.spendid.operations.api;

import java.util.UUID;
import java.util.function.Consumer;

public interface CommandLog {
	enum Operation {
		CREATE_ACCOUNT, UPDATE_ACCOUNT, CREATE_CATEGORY, UPDATE_CATEGORY, CREATE_PAYEE, UPDATE_PAYEE,
		POST_TRANSACTION, CREATE_EVENT, ADD_PARTICIPANT, RECORD_EVENT_EXPENSE, REVERSE_EVENT_EXPENSE,
		SETTLE_EVENT, REVERSE_SETTLEMENT, CREATE_LOAN, REPAY_LOAN, SCHEDULE_LOAN,
		CREATE_FUND, MOVE_FUNDS, SET_BUDGET, IMPORT_STATEMENT, REVIEW_STATEMENT
	}

	record Result(UUID id) {}

	/** The caller owns the transaction. Only the first attempt runs the mutation. */
	Result execute(Operation operation, UUID key, UUID resourceId, Object request, Consumer<byte[]> mutation);
}
