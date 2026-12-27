package com.spendid.imports;

import java.time.LocalDate;
import java.util.UUID;

import com.spendid.imports.ReviewModels.*;
import com.spendid.operations.api.CommandLog.Result;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/imports")
class ReviewController {
	private final StatementReview reviews;

	ReviewController(StatementReview reviews) {
		this.reviews = reviews;
	}

	@GetMapping("/rows/{id}")
	Review review(@PathVariable UUID id) {
		return reviews.review(id);
	}

	@PostMapping("/rows/{id}")
	@ResponseStatus(HttpStatus.CREATED)
	Result decide(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody Decision decision) {
		return reviews.decide(id,key,decision);
	}

	@GetMapping("/reconciliation")
	Reconciliation reconcile(@RequestParam UUID accountId, @RequestParam LocalDate from, @RequestParam LocalDate to) {
		return reviews.reconcile(accountId,from,to);
	}
}
