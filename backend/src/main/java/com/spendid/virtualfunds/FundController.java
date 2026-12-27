package com.spendid.virtualfunds;

import java.util.List;
import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.virtualfunds.FundModels.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/funds")
class FundController {
	private final FundService service;

	FundController(FundService service) {
		this.service = service;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Result create(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Create request) {
		return service.create(key, request);
	}

	@PostMapping("/movements")
	@ResponseStatus(HttpStatus.CREATED)
	Result move(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Move request) {
		return service.move(key, request);
	}

	@GetMapping
	Pool pool() {
		return service.pool();
	}

	@GetMapping("/movements")
	List<Movement> history() {
		return service.history();
	}
}
