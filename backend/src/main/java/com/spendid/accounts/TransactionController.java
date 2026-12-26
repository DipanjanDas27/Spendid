package com.spendid.accounts;

import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.ManualPosting;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
class TransactionController {
	private final AccountService accounts;

	TransactionController(AccountService accounts) {
		this.accounts = accounts;
	}

	@PostMapping("/api/transactions")
	@ResponseStatus(HttpStatus.CREATED)
	Result post(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody ManualPosting request) {
		return accounts.post(key, request);
	}
}
