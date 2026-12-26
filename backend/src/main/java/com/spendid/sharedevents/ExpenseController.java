package com.spendid.sharedevents;

import java.util.List;
import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.sharedevents.EventModels.Expense;
import com.spendid.sharedevents.EventModels.RecordExpense;
import com.spendid.sharedevents.EventModels.ReverseExpense;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/events/{event}/expenses")
class ExpenseController {
	private final ExpenseService expenses;

	ExpenseController(ExpenseService expenses) {
		this.expenses = expenses;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Result record(@PathVariable UUID event, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody RecordExpense body) {
		return expenses.record(event, key, body);
	}

	@PostMapping("/{expense}/reversals")
	@ResponseStatus(HttpStatus.CREATED)
	Result reverse(@PathVariable UUID event, @PathVariable UUID expense,
			@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody ReverseExpense body) {
		return expenses.reverse(event, expense, key, body);
	}

	@GetMapping
	List<Expense> list(@PathVariable UUID event) {
		return expenses.list(event);
	}
}
