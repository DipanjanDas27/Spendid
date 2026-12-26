package com.spendid.sharedevents;

import java.util.List;
import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.sharedevents.SettlementModels.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/events/{event}/settlements")
class SettlementController {
	private final SettlementService settlements;

	SettlementController(SettlementService settlements) {
		this.settlements = settlements;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Result record(@PathVariable UUID event, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody Payment payment) {
		return settlements.record(event, key, payment);
	}

	@PostMapping("/{id}/reversals")
	@ResponseStatus(HttpStatus.CREATED)
	Result reverse(@PathVariable UUID event, @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody Reversal body) {
		return settlements.reverse(event, id, key, body);
	}

	@GetMapping
	List<Receipt> history(@PathVariable UUID event) {
		return settlements.history(event);
	}

	@GetMapping("/summary")
	Summary summary(@PathVariable UUID event) {
		return settlements.summary(event);
	}
}
