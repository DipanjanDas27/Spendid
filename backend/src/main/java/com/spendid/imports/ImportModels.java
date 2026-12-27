package com.spendid.imports;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.spendid.imports.StatementReader.Cell;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class ImportModels {
	private ImportModels() {}

	enum Delimiter { COMMA, SEMICOLON, TAB }
	enum Dates { ISO, DAY_FIRST, MONTH_FIRST }
	enum Direction { DEBIT, CREDIT }

	record Mapping(@NotBlank String date, @NotBlank String description, @NotNull Dates dateFormat,
			@Nullable String debit, @Nullable String credit,
			@Nullable String sourceId, @Nullable String reference, @Nullable String currency,
			@Nullable Integer headerRow, @Nullable Delimiter delimiter, @Nullable String sheet) {}

	record Normalized(@Nullable LocalDate date, String description, @Nullable String amount,
			@Nullable Direction direction, @Nullable String currency, @Nullable String sourceId,
			@Nullable String reference) {}

	record Staged(int sourceRow, List<Cell> raw, Normalized normalized, List<String> issues) {}
	record Parsed(String format, @Nullable String sheet, List<String> headers, List<Staged> records) {}

	record Batch(UUID id, UUID accountId, String filename, String format, @Nullable String sheet,
			Instant importedAt, String status, int rowCount, int flaggedCount) {}

	record ReviewRow(UUID id, int sourceRow, JsonNode raw, JsonNode normalized, JsonNode issues, String status, @Nullable UUID transactionId) {}
	record Detail(Batch batch, JsonNode headers, JsonNode mapping, List<ReviewRow> records, boolean hasMore) {}
}
