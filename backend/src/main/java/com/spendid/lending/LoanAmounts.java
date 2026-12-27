package com.spendid.lending;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

final class LoanAmounts {
	private static final Pattern INR = Pattern.compile("[0-9]{1,15}([.][0-9]{1,2})?");

	private LoanAmounts() {}

	static BigDecimal parse(JsonNode value) {
		if (!value.isString() || !INR.matcher(value.asString()).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a nonnegative INR decimal string");
		}
		return new BigDecimal(value.asString()).setScale(2);
	}

	static String money(BigDecimal amount) {
		return amount.setScale(2).toPlainString();
	}
}
