package com.spendid.imports;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipInputStream;

import org.apache.commons.csv.CSVFormat;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class StatementReader {
	private static final int MAX_ROWS = 10000;
	private static final int MAX_COLUMNS = 128;
	private static final int MAX_CELLS = 200000;
	private static final int MAX_CHARACTERS = 4_000_000;

	enum Type { TEXT, NUMBER, FORMULA, ERROR, BOOLEAN, BLANK }
	record Cell(Type type, String value) {}
	record Row(int number, List<Cell> cells) {}
	record Source(String format, @Nullable String sheet, boolean date1904, List<Row> rows) {}

	private final List<Row> rows = new ArrayList<>();
	private int cells;
	private int characters;

	Source read(byte[] bytes, String filename, @Nullable String sheet, char delimiter) {
		try {
			String name = filename.toLowerCase(Locale.ROOT);
			if (name.endsWith(".csv") && sheet == null) {
				return csv(bytes, delimiter);
			}
			if (name.endsWith(".xlsx")) {
				return workbook(bytes, sheet);
			}
			throw invalid("Use a UTF-8 CSV without a sheet name or an XLSX workbook");
		} catch (ResponseStatusException ex) {
			throw ex;
		} catch (IOException | RuntimeException ex) {
			// Parser exception messages may contain sensitive statement data.
			throw invalid("Cannot read the statement. Check the format, encoding and file contents");
		}
	}

	private void add(int number, List<Cell> values) {
		cells += values.size();
		for (var value : values) {
			characters += value.value().length();
			if (value.value().length() > 32767 || value.value().indexOf(0) >= 0) {
				throw invalid("Invalid or oversized cell");
			}
		}
		if (rows.size() >= MAX_ROWS || values.size() > MAX_COLUMNS || cells > MAX_CELLS || characters > MAX_CHARACTERS) {
			throw invalid("Statement exceeds import limits");
		}
		rows.add(new Row(number, values));
	}

	private Source csv(byte[] bytes, char delimiter) throws IOException {
		int start = bytes.length >= 3 && bytes[0] == (byte) 0xef && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf ? 3 : 0;
		var format = CSVFormat.RFC4180.builder().setDelimiter(delimiter).get();
		try (var input = new ByteArrayInputStream(bytes, start, bytes.length - start);
				var parser = format.parse(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()))) {
			for (var record : parser) {
				if (record.size() > MAX_COLUMNS) {
					throw invalid("Too many CSV columns");
				}
				var values = new ArrayList<Cell>();
				for (String text : record) {
					values.add(new Cell(Type.TEXT, text));
				}
				add(Math.toIntExact(record.getRecordNumber()), values);
			}
		}
		return new Source("CSV", null, false, rows);
	}

	// Bound the entire expanded archive, including worksheets outside the requested one.
	private void checkArchive(byte[] bytes) throws IOException {
		int entries = 0;
		int expanded = 0;
		var buffer = new byte[8192];
		try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				if (++entries > 256 || entry.getName().toLowerCase(Locale.ROOT).endsWith("vbaproject.bin")) {
					throw invalid("Unsupported workbook contents");
				}
				for (int read; (read = zip.read(buffer)) != -1;) {
					expanded += read;
					if (expanded > 12 * 1024 * 1024) {
						throw invalid("Expanded workbook exceeds import limits");
					}
				}
			}
		}
	}

	private Source workbook(byte[] bytes, @Nullable String name) throws IOException {
		checkArchive(bytes);
		try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
			if (book.isMacroEnabled() || (name == null && book.getNumberOfSheets() != 1)) {
				throw invalid("Use a macro-free workbook and select a sheet for multi-sheet files");
			}
			var sheet = name == null ? book.getSheetAt(0) : book.getSheet(name);
			if (sheet == null) {
				throw invalid("Requested worksheet not found");
			}
			for (var row : sheet) {
				if (row.getLastCellNum() > MAX_COLUMNS) {
					throw invalid("Too many worksheet columns");
				}
				var values = new ArrayList<Cell>();
				for (int i = 0; i < row.getLastCellNum(); i++) {
					values.add(cell((XSSFCell) row.getCell(i)));
				}
				add(row.getRowNum() + 1, values);
			}
			return new Source("XLSX", sheet.getSheetName(), book.isDate1904(), rows);
		}
	}

	private Cell cell(@Nullable XSSFCell cell) {
		if (cell == null) {
			return new Cell(Type.BLANK, "");
		}
		return switch (cell.getCellType()) {
			case STRING -> new Cell(Type.TEXT, cell.getStringCellValue());
			case NUMERIC -> new Cell(Type.NUMBER, cell.getRawValue());
			case FORMULA -> new Cell(Type.FORMULA, cell.getCellFormula());
			case ERROR -> new Cell(Type.ERROR, cell.getRawValue());
			case BOOLEAN -> new Cell(Type.BOOLEAN, cell.getRawValue());
			default -> new Cell(Type.BLANK, "");
		};
	}

	static ResponseStatusException invalid(String message) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
	}
}
