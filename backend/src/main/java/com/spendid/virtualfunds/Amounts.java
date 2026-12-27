package com.spendid.virtualfunds;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

final class Amounts {
	private static final Pattern INR = Pattern.compile("[0-9]{1,15}([.][0-9]{1,2})?");

	private Amounts() {}

	static BigDecimal positive(JsonNode input) {
		if (input.isString() && INR.matcher(input.asString()).matches()) {
			var value = new BigDecimal(input.asString());
			if (value.signum() > 0) {
				return value.setScale(2);
			}
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a positive INR decimal string");
	}

	static String money(BigDecimal amount) {
		return amount.setScale(2).toPlainString();
	}
}
