package com.spendid.sharedevents;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class EventModels {
	private EventModels() {}

	record Create(@NotBlank @Size(max = 200) String name, @Nullable String description,
			@Nullable LocalDate eventDate, @NotBlank @Size(max = 150) String ownerName) {}

	record AddParticipant(@NotBlank @Size(max = 150) String name,
			@Nullable @Size(max = 255) String contactReference) {}

	record Participant(UUID id, String name, @Nullable String contactReference, String type, int position) {}

	record Event(UUID id, String name, @Nullable String description, @Nullable LocalDate eventDate,
			String status, List<Participant> participants) {}

	enum Method { EQUAL, CUSTOM, PERCENTAGE }

	record Share(@NotNull UUID participantId, @Nullable JsonNode value) {}

	record SplitRequest(@NotNull Method method, @NotNull @Pattern(regexp = "INR") String currency,
			@NotNull JsonNode amount, @NotEmpty List<@NotNull @Valid Share> shares) {}

	record Allocation(UUID participantId, String amount) {}

	record Split(String currency, String amount, Method method, List<Allocation> allocations) {}

	record RecordExpense(@NotNull UUID payerId, @Nullable UUID accountId, @Nullable UUID categoryId,
			@NotNull LocalDate effectiveDate, @NotBlank String description, @NotNull @Valid SplitRequest split) {}

	record ReverseExpense(@NotBlank String reason) {}

	record Expense(UUID id, UUID payerId, LocalDate effectiveDate, String description,
			@Nullable UUID transactionId, @Nullable UUID reversedBy, @Nullable String reversalReason, Split split) {}

	record ParticipantBalance(UUID participantId, String name, String paid, String share,
			String contributions, String collections, String owedToParticipant, String owedByParticipant, String netBalance) {}

	record Debt(UUID debtorId, UUID creditorId, String amount) {}

	record Balances(String currency, String totalExpenses, List<ParticipantBalance> participants,
			List<Debt> debts) {}
}
