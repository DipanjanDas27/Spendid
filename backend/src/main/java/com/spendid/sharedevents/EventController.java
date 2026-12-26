package com.spendid.sharedevents;

import java.util.List;
import java.util.UUID;

import com.spendid.operations.api.CommandLog.Result;
import com.spendid.sharedevents.EventModels.AddParticipant;
import com.spendid.sharedevents.EventModels.Balances;
import com.spendid.sharedevents.EventModels.Create;
import com.spendid.sharedevents.EventModels.Event;
import com.spendid.sharedevents.EventModels.Split;
import com.spendid.sharedevents.EventModels.SplitRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/events")
class EventController {
	private final EventService events;

	EventController(EventService events) {
		this.events = events;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Result create(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Create request) {
		return events.create(key, request);
	}

	@PostMapping("/{id}/participants")
	@ResponseStatus(HttpStatus.CREATED)
	Result add(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody AddParticipant request) {
		return events.add(id, key, request);
	}

	@GetMapping
	List<Event> list() {
		return events.list();
	}

	@GetMapping("/{id}")
	Event get(@PathVariable UUID id) {
		return events.get(id);
	}

	@PostMapping("/{id}/split-preview")
	Split preview(@PathVariable UUID id, @Valid @RequestBody SplitRequest request) {
		return events.preview(id, request);
	}

	@GetMapping("/{id}/balances")
	Balances balances(@PathVariable UUID id) {
		return events.balances(id);
	}
}
