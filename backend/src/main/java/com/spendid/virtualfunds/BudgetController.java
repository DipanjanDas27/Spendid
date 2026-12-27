package com.spendid.virtualfunds;

import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.virtualfunds.BudgetModels.Month;
import com.spendid.virtualfunds.BudgetModels.SetLimit;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/budgets")
class BudgetController {
	private final BudgetService service;

	BudgetController(BudgetService service) {
		this.service = service;
	}

	@PutMapping("/{month}/{categoryId}")
	Result set(@PathVariable String month, @PathVariable UUID categoryId,
			@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody SetLimit request) {
		return service.set(month, categoryId, key, request);
	}

	@GetMapping
	Month list(@RequestParam(required = false) @Nullable String month) {
		return service.list(month);
	}
}
