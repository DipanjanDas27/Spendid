package com.spendid.lending;

import java.util.UUID;

import com.spendid.lending.LoanModels.*;
import com.spendid.operations.api.CommandLog.Result;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/loans")
class LoanController {
	private final LoanService loans;

	LoanController(LoanService loans) {
		this.loans = loans;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Result create(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Create body) {
		return loans.create(key, body);
	}

	@PostMapping("/{id}/repayments")
	@ResponseStatus(HttpStatus.CREATED)
	Result repay(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody Repay body) {
		return loans.repay(id, key, body);
	}
}
