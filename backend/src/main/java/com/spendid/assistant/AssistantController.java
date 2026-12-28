package com.spendid.assistant;

import java.time.YearMonth;
import java.util.List;

import com.spendid.transactions.api.CategoryChoices;
import com.spendid.transactions.api.ManualPosting;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/assistant")
class AssistantController {
	private final CategoryChoices choices;
	private final MonthlyFigures figures;
	private final ModelClient model;
	private final ObjectMapper mapper;

	AssistantController(CategoryChoices choices, MonthlyFigures figures, ModelClient model, ObjectMapper mapper) {
		this.choices = choices;
		this.figures = figures;
		this.model = model;
		this.mapper = mapper;
	}

	record Category(@NotBlank @Size(max=500) String description, @NotNull ManualPosting.Kind kind,
			@Nullable JsonNode approved) {}
	record Insights(@NotNull YearMonth month, @Nullable JsonNode approved) {}
	record Options(String description, List<String> categories) {}
	record Preview(String destination, String model, Object data) {}
	record Reply(@Nullable Preview preview, CategoryChoices.@Nullable Choice suggestion, @Nullable String message) {}

	@PostMapping("/category")
	Reply category(@Valid @RequestBody Category request) {
		var active = choices.active(request.kind());
		if (active.isEmpty()) return message("Add an active category of this type first.");
		if (active.size() > 100) return message("Choose manually when there are more than 100 categories.");
		var data = new Options(request.description(), active.stream().map(CategoryChoices.Choice::name).toList());
		var preview = new Preview(model.destination(), model.name(), data);
		if (request.approved() == null) return review(preview);
		verify(preview, request.approved());
		int index = model.choose("Choose the best category for this description from categories.", data, active.size());
		return index == 0 ? message("No clear match. Choose a category yourself.")
				: new Reply(null, active.get(index - 1), null);
	}

	@PostMapping("/insights")
	Reply insights(@Valid @RequestBody Insights request) {
		var month = request.month();
		if (month.getYear() < 2 || month.getYear() > 9998) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		var data = figures.compare(month);
		if (data.totalsINR().isEmpty() && request.approved() == null) {
			return message("No monthly totals changed. Nothing was sent to AI.");
		}
		var preview = new Preview(model.destination(), model.name(), data);
		if (request.approved() == null) return review(preview);
		verify(preview, request.approved());
		var totals = data.totalsINR();
		if (totals.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT);
		int index = model.choose("Pick the most noteworthy monthly change from totalsINR.",
				data, totals.size());
		return message(index == 0 ? "No clear change to highlight." : totals.get(index - 1).highlight());
	}

	private Reply review(Preview preview) {
		return model.enabled() ? new Reply(preview, null, null) : message("AI is off. Check the backend provider settings.");
	}

	private void verify(Preview preview, JsonNode approved) {
		if (!model.enabled() || !mapper.valueToTree(preview).equals(approved)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
	}

	private Reply message(String text) {
		return new Reply(null, null, text);
	}
}
