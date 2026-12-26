package com.spendid.accounts;

import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.Correction;
import com.spendid.transactions.api.ManualPosting;
import com.spendid.transactions.api.Refund;
import com.spendid.transactions.api.Transfer;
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

	@PostMapping("/api/transfers")
	@ResponseStatus(HttpStatus.CREATED)
	Result transfer(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Transfer request) {
		return accounts.transfer(key, request);
	}

	@PostMapping("/api/transactions/{id}/corrections")
	@ResponseStatus(HttpStatus.CREATED)
	Result correct(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody Correction request) {
		return accounts.correct(id, key, request);
	}

	@PostMapping("/api/refunds")
	@ResponseStatus(HttpStatus.CREATED)
	Result refund(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Refund request) {
		return accounts.refund(key, request);
	}
}
