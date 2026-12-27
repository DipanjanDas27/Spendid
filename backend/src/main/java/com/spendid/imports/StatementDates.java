package com.spendid.imports;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;

import com.spendid.imports.ImportModels.Dates;

final class StatementDates {
	private StatementDates() {}

	static LocalDate text(String value, Dates format) {
		if (format == Dates.ISO) {
			return LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
		}
		var order = format == Dates.DAY_FIRST ? "d/M/uuuu" : "M/d/uuuu";
		return LocalDate.parse(value.replace('-', '/'), DateTimeFormatter.ofPattern(order, Locale.ROOT)
				.withResolverStyle(ResolverStyle.STRICT));
	}

	static LocalDate excel(String value, boolean date1904) {
		// The fraction represents local time of day. Excel's 1900 calendar includes a fictitious leap day.
		if (!value.matches("[0-9]{1,7}([.][0-9]+)?")) {
			throw new DateTimeException("Invalid Excel serial");
		}
		long days = new BigDecimal(value).longValue();
		if (date1904) {
			return LocalDate.of(1904,1,1).plusDays(days);
		}
		if (days == 0 || days == 60) {
			throw new DateTimeException("Invalid Excel date");
		}
		return LocalDate.of(1899,12,31).plusDays(days > 60 ? days - 1 : days);
	}
}
