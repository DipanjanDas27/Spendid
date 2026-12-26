package com.spendid.sharedevents;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.spendid.sharedevents.EventModels.Balances;
import com.spendid.sharedevents.EventModels.Debt;
import com.spendid.sharedevents.EventModels.Participant;
import com.spendid.sharedevents.EventModels.ParticipantBalance;

/** One read-only snapshot. Direct debts remain distinct from each person's net position. */
final class EventBalances {
	private static final class Totals {
		final Participant participant;
		BigDecimal paid = BigDecimal.ZERO;
		BigDecimal share = BigDecimal.ZERO;
		BigDecimal receivable = BigDecimal.ZERO;
		BigDecimal payable = BigDecimal.ZERO;
		BigDecimal contributions = BigDecimal.ZERO;
		BigDecimal collections = BigDecimal.ZERO;

		Totals(Participant participant) {
			this.participant = participant;
		}

		ParticipantBalance balance() {
			return new ParticipantBalance(participant.id(), participant.name(), money(paid), money(share),
					money(contributions), money(collections), money(receivable), money(payable), money(receivable.subtract(payable)));
		}
	}

	private final Map<UUID, Totals> totals = new LinkedHashMap<>();
	private final List<Debt> debts = new ArrayList<>();
	private BigDecimal total = BigDecimal.ZERO;

	EventBalances(List<Participant> roster) {
		for (var participant : roster) {
			totals.put(participant.id(), new Totals(participant));
		}
	}

	void add(UUID payerId, UUID participantId, BigDecimal amount, BigDecimal settled) {
		var payer = totals.get(payerId);
		var participant = totals.get(participantId);
		total = total.add(amount);
		payer.paid = payer.paid.add(amount);
		participant.share = participant.share.add(amount);
		payer.collections = payer.collections.add(settled);
		participant.contributions = participant.contributions.add(settled);
		var due = amount.subtract(settled);
		if (!payerId.equals(participantId) && due.signum() > 0) {
			payer.receivable = payer.receivable.add(due);
			participant.payable = participant.payable.add(due);
			debts.add(new Debt(participantId, payerId, money(due)));
		}
	}

	Balances result() {
		return new Balances("INR", money(total), totals.values().stream().map(t -> t.balance()).toList(),
				List.copyOf(debts));
	}

	private static String money(BigDecimal amount) {
		return amount.setScale(2).toPlainString();
	}
}
