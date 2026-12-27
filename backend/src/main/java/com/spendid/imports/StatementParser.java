package com.spendid.imports;

import static com.spendid.imports.StatementReader.invalid;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import com.spendid.imports.ImportModels.*;
import com.spendid.imports.StatementReader.*;
import org.jspecify.annotations.Nullable;

final class StatementParser {
	private final Mapping mapping;
	private final LocalDate opened;
	private final LocalDate today;

	StatementParser(Mapping mapping, LocalDate opened, LocalDate today) {
		this.mapping = mapping;
		this.opened = opened;
		this.today = today;
	}

	Parsed parse(byte[] bytes, String filename) {
		char delimiter = switch (mapping.delimiter()) {
			case null -> ',';
			case COMMA -> ',';
			case TAB -> '\t';
			case SEMICOLON -> ';';
		};
		var source = new StatementReader().read(bytes, filename, mapping.sheet(), delimiter);
		int number = mapping.headerRow() == null ? 1 : mapping.headerRow();
		var header = source.rows().stream().filter(r -> r.number() == number).findFirst()
				.orElseThrow(() -> invalid("Header row not found"));
		if (header.cells().stream().anyMatch(c -> c.type() == Type.FORMULA || c.type() == Type.ERROR)) {
			throw invalid("Invalid statement header");
		}
		var names = header.cells().stream().map(Cell::value).toList();
		var columns = new Columns(names);
		List<Staged> records = new ArrayList<>();
		for (var row : source.rows()) {
			if (row.number() <= number || row.cells().stream().allMatch(c -> c.value().isBlank())) {
				continue;
			}
			records.add(columns.normalize(row, source.date1904()));
		}
		if (records.isEmpty()) {
			throw invalid("No statement rows after header");
		}
		return new Parsed(source.format(), source.sheet(), names, records);
	}

	private final class Columns {
		private final List<String> headers;
		private final HashSet<Integer> assigned = new HashSet<>();
		private final int date;
		private final int description;
		private final int debit;
		private final int credit;
		private final int sourceId;
		private final int reference;
		private final int currency;

		Columns(List<String> headers) {
			this.headers = headers.stream().map(String::strip).toList();
			date = index(mapping.date());
			description = index(mapping.description());
			sourceId = index(mapping.sourceId());
			reference = index(mapping.reference());
			currency = index(mapping.currency());
			debit = index(mapping.debit());
			credit = index(mapping.credit());
			if (debit < 0 || credit < 0) {
				throw invalid("Map both debit and credit columns");
			}
		}

		private int index(@Nullable String column) {
			if (column == null) {
				return -1;
			}
			String name = column.strip();
			int i = headers.indexOf(name);
			if (name.isEmpty() || i < 0 || i != headers.lastIndexOf(name) || !assigned.add(i)) {
				throw invalid("Mapped columns must exist, be unique and have distinct roles");
			}
			return i;
		}

		Staged normalize(Row row, boolean date1904) {
			var issues = new ArrayList<String>();
			if (row.cells().size() > headers.size()) {
				issues.add("EXTRA_COLUMNS");
			}
			if (row.cells().stream().anyMatch(c -> c.type() == Type.FORMULA || c.type() == Type.ERROR)) {
				issues.add("FORMULA_OR_CELL_ERROR");
			}
			LocalDate posted = null;
			try {
				var cell = get(row, date);
				var value = cell.type() == Type.NUMBER ? StatementDates.excel(cell.value(), date1904)
						: StatementDates.text(text(row, date), mapping.dateFormat());
				if (value.getYear() < 1 || value.getYear() > 9999) {
					throw new DateTimeException("Date out of range");
				}
				posted = value;
				if (posted.isBefore(opened) || posted.isAfter(today)) {
					issues.add("OUTSIDE_ACCOUNT_PERIOD");
				}
			} catch (DateTimeException ex) {
				issues.add("INVALID_DATE");
			}
			var memo = text(row, description);
			if (memo.isEmpty()) {
				issues.add("MISSING_DESCRIPTION");
			}
			var code = currency < 0 ? "INR" : text(row, currency).toUpperCase(Locale.ROOT);
			if (!code.equals("INR")) {
				issues.add("CHECK_CURRENCY");
			}
			if (text(row,sourceId).length()>512) issues.add("INVALID_SOURCE_ID");
			var movement = movement(row, issues);
			return new Staged(row.number(), row.cells(), new Normalized(posted, memo, movement.amount(),
					movement.direction(), code, optional(row,sourceId), optional(row,reference)), issues);
		}

		private Movement movement(Row row, List<String> issues) {
			try {
				var out = optionalAmount(get(row, debit));
				var in = optionalAmount(get(row, credit));
				if (out.signum() > 0 && in.signum() == 0) {
					return new Movement(out.setScale(2).toPlainString(), Direction.DEBIT);
				}
				if (in.signum() > 0 && out.signum() == 0) {
					return new Movement(in.setScale(2).toPlainString(), Direction.CREDIT);
				}
				issues.add("AMBIGUOUS_DIRECTION");
			} catch (NumberFormatException ex) {
				issues.add("INVALID_AMOUNT");
			}
			return new Movement(null, null);
		}
	}

	private record Movement(@Nullable String amount, @Nullable Direction direction) {}

	private static BigDecimal optionalAmount(Cell cell) {
		String value = switch (cell.type()) {
			case BLANK -> "";
			case NUMBER, TEXT -> cell.value().strip();
			default -> throw new NumberFormatException();
		};
		if (value.isEmpty()) {
			return BigDecimal.ZERO;
		}
		if (!value.matches("[0-9]{1,15}([.][0-9]{1,2})?")) {
			throw new NumberFormatException();
		}
		return new BigDecimal(value);
	}

	private static Cell get(Row row, int index) {
		return index < 0 || index >= row.cells().size() ? new Cell(Type.BLANK, "") : row.cells().get(index);
	}

	private static String text(Row row, int index) {
		var cell = get(row,index);
		return switch (cell.type()) {
			case TEXT, NUMBER -> cell.value().strip();
			default -> "";
		};
	}

	private static @Nullable String optional(Row row, int index) {
		var value = text(row,index);
		return value.isEmpty() ? null : value;
	}
}
