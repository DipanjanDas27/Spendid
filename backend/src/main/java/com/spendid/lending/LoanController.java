package com.spendid.lending;

import java.util.List;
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

	private final LoanQueries queries;

	LoanController(LoanService loans, LoanQueries queries) {
		this.queries = queries;
		this.loans = loans;
	}

	@GetMapping
	List<Loan> list() {
		return queries.list();
	}

	@GetMapping("/{id}")
	Detail detail(@PathVariable UUID id) {
		return queries.detail(id);
	}

	@GetMapping("/summary")
	Summary summary() {
		return queries.summary();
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

	@PostMapping("/{id}/schedule")
	@ResponseStatus(HttpStatus.CREATED)
	Result schedule(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody Schedule body) {
		return loans.schedule(id, key, body);
	}
}
