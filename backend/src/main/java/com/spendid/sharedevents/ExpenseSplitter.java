package com.spendid.sharedevents;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.spendid.sharedevents.EventModels.Allocation;
import com.spendid.sharedevents.EventModels.Method;
import com.spendid.sharedevents.EventModels.Participant;
import com.spendid.sharedevents.EventModels.Share;
import com.spendid.sharedevents.EventModels.Split;
import com.spendid.sharedevents.EventModels.SplitRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

final class ExpenseSplitter {
	private static final Pattern INR = Pattern.compile("[0-9]{1,15}([.][0-9]{1,2})?");
	private static final Pattern PERCENT = Pattern.compile("[0-9]+([.][0-9]+)?");

	private ExpenseSplitter() {}

	private record Portion(Participant participant, long paise, BigDecimal remainder) {}

	static Split calculate(List<Participant> roster, SplitRequest request) {
		long total = decimal(request.amount(), INR).movePointRight(2).longValueExact();
		if (total == 0) {
			throw invalid("Expense must be positive");
		}
		var selected = new HashMap<UUID, Share>();
		for (var share : request.shares()) {
			if (selected.put(share.participantId(), share) != null) {
				throw invalid("Each participant may appear only once");
			}
		}
		// Custom weights are already paise. The other methods apportion the total by exact ratios.
		var denominator = switch (request.method()) {
			case EQUAL -> BigDecimal.valueOf(selected.size());
			case CUSTOM -> BigDecimal.valueOf(total);
			case PERCENTAGE -> BigDecimal.valueOf(100);
		};
		var portions = new ArrayList<Portion>();
		var weightSum = BigDecimal.ZERO;
		long left = total;
		for (var participant : roster) {
			var share = selected.remove(participant.id());
			if (share == null) {
				continue;
			}
			var weight = weight(request.method(), share.value());
			weightSum = weightSum.add(weight);
			if (weightSum.compareTo(denominator) > 0) {
				throw invalid("Shares exceed the required total");
			}
			var parts = BigDecimal.valueOf(total).multiply(weight).divideAndRemainder(denominator);
			long whole = parts[0].longValueExact();
			portions.add(new Portion(participant, whole, parts[1]));
			left -= whole;
		}
		if (!selected.isEmpty()) {
			throw invalid("All participants must belong to this event");
		}
		if (weightSum.compareTo(denominator) != 0) {
			throw invalid("Amounts must equal the expense or percentages must total 100");
		}

		// All remainders share a denominator. Compare them directly without rounding ratios.
		portions.sort(Comparator.comparing((Portion p) -> p.remainder()).reversed()
				.thenComparingInt(p -> p.participant().position()));
		for (int i = 0; i < left; i++) {
			var p = portions.get(i);
			portions.set(i, new Portion(p.participant(), p.paise() + 1, p.remainder()));
		}
		portions.sort(Comparator.comparingInt(p -> p.participant().position()));
		var allocations = portions.stream()
				.map(p -> new Allocation(p.participant().id(), money(p.paise()))).toList();
		return new Split("INR", money(total), request.method(), allocations);
	}

	private static BigDecimal weight(Method method, @Nullable JsonNode value) {
		return switch (method) {
			case EQUAL -> {
				if (value != null && !value.isNull()) {
					throw invalid("Equal shares do not accept values");
				}
				yield BigDecimal.ONE;
			}
			case CUSTOM -> decimal(value, INR).movePointRight(2);
			case PERCENTAGE -> decimal(value, PERCENT);
		};
	}

	private static BigDecimal decimal(@Nullable JsonNode value, Pattern format) {
		if (value == null || !value.isString() || !format.matcher(value.asString()).matches()) {
			throw invalid("Use a nonnegative decimal string with at most two fractional digits for INR");
		}
		return new BigDecimal(value.asString());
	}

	private static String money(long paise) {
		return BigDecimal.valueOf(paise, 2).toPlainString();
	}

	private static ResponseStatusException invalid(String message) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
	}
}
