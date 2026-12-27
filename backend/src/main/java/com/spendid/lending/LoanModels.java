package com.spendid.lending;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.spendid.transactions.api.LoanLedger.Direction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class LoanModels {
	private LoanModels() {}

	record Create(@NotNull Direction direction, @NotNull UUID accountId, @NotNull LocalDate issueDate,
			@NotNull @Pattern(regexp = "INR") String currency, @NotNull JsonNode principal,
			@Nullable UUID partyId, @Nullable @Size(max = 150) String counterpartyName,
			@JsonInclude(JsonInclude.Include.NON_NULL) @Valid @Nullable Schedule schedule) {}

	record Repay(@NotNull UUID accountId, @NotNull LocalDate repaymentDate,
			@NotNull @Pattern(regexp = "INR") String currency,
			@NotNull JsonNode principal, @NotNull JsonNode interest) {}

	record Due(@NotNull LocalDate dueDate, @NotNull JsonNode principal) {}

	record Schedule(@Nullable LocalDate dueDate, @Nullable List<@NotNull @Valid Due> installments) {}

	record Installment(LocalDate dueDate, String principal, String paid, String remaining, String status) {}

	record Payment(UUID id, LocalDate repaymentDate, String principal, String interest, String total) {}

	record Loan(UUID id, UUID partyId, String counterpartyName, Direction direction, String currency,
			LocalDate issueDate, @Nullable LocalDate dueDate, @Nullable LocalDate nextDueDate,
			String principal, String principalPaid, String interestPaid, String outstandingPrincipal,
			String overduePrincipal, String status) {}

	record Detail(Loan loan, List<Installment> installments, List<Payment> repayments) {}

	record PartyBalance(UUID partyId, String name, String receivable, String liability,
			String overdueReceivable, String overdueLiability) {}

	record Summary(String currency, String receivable, String liability, String overdueReceivable,
			String overdueLiability, List<PartyBalance> parties) {}
}
