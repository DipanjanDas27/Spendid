package com.spendid.imports;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.spendid.imports.ImportModels.Direction;
import com.spendid.imports.ImportModels.Normalized;
import com.spendid.transactions.api.StatementLedger.Movement;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class ReviewModels {
	private ReviewModels() {}

	enum Action { EDIT, IGNORE, LINK, INCOME, EXPENSE, TRANSFER }

	record Decision(@NotNull Action action, @NotBlank @Size(max=500) String reason, @NotBlank String version,
			@Nullable Boolean reviewedMatches, @Nullable UUID transactionId, @Nullable UUID otherAccountId, @Nullable UUID categoryId,
			@Nullable UUID payeeId, @Nullable JsonNode correction) {}

	record Item(UUID id, UUID accountId, UUID batchId, int sourceRow, Normalized data, JsonNode issues,
			String status, @Nullable UUID revision, @Nullable UUID transactionId) {
		BigDecimal signed() {
			var value = new BigDecimal(data.amount());
			return data.direction()==Direction.DEBIT ? value.negate() : value;
		}
	}

	record Candidate(Item row, List<String> reasons) {}
	record Evidence(Item row, List<Candidate> statements, List<Movement> ledger) {}
	record Review(String version, Evidence evidence, List<JsonNode> history) {}
	record Reconciliation(String statementNet, String ledgerNet, String difference,
			List<UUID> unresolvedRows, List<UUID> undatedRows, List<Movement> unmatchedLedger) {}
}
