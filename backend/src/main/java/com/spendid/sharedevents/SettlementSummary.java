package com.spendid.sharedevents;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.spendid.sharedevents.SettlementModels.*;

/** Fold active allocations in bill order, keeping gross payments separate from debts. */
final class SettlementSummary {
	private static final class BillState {
		final UUID id;
		final UUID creditor;
		final String description;
		final LocalDate date;
		final BigDecimal amount;
		final List<Obligation> obligations = new ArrayList<>();
		BigDecimal owed = BigDecimal.ZERO;
		BigDecimal settled = BigDecimal.ZERO;

		BillState(UUID id, UUID creditor, String description, LocalDate date, BigDecimal amount) {
			this.id = id;
			this.creditor = creditor;
			this.description = description;
			this.date = date;
			this.amount = amount;
		}

		Bill result() {
			return new Bill(id, creditor, description, date, money(amount), totals(owed, settled), List.copyOf(obligations));
		}
	}

	private final List<BillState> bills = new ArrayList<>();

	void add(UUID expense, UUID creditor, String description, LocalDate date, BigDecimal amount,
			UUID participant, BigDecimal share, BigDecimal paid) {
		if (bills.isEmpty() || !bills.getLast().id.equals(expense)) {
			bills.add(new BillState(expense, creditor, description, date, amount));
		}
		if (creditor.equals(participant) || share.signum() == 0) {
			return;
		}
		var bill = bills.getLast();
		bill.obligations.add(new Obligation(participant, totals(share, paid)));
		bill.owed = bill.owed.add(share);
		bill.settled = bill.settled.add(paid);
	}

	Summary result() {
		var gross = BigDecimal.ZERO;
		var owed = BigDecimal.ZERO;
		var settled = BigDecimal.ZERO;
		var expenses = new ArrayList<Bill>();
		for (var bill : bills) {
			gross = gross.add(bill.amount);
			owed = owed.add(bill.owed);
			settled = settled.add(bill.settled);
			expenses.add(bill.result());
		}
		return new Summary("INR", money(gross), totals(owed, settled), expenses);
	}

	private static Totals totals(BigDecimal owed, BigDecimal settled) {
		var due = owed.subtract(settled);
		Status status;
		if (owed.signum() == 0) {
			status = Status.NO_OBLIGATIONS;
		} else if (due.signum() == 0) {
			status = Status.SETTLED;
		} else {
			status = settled.signum() == 0 ? Status.UNPAID : Status.PARTIALLY_SETTLED;
		}
		return new Totals(money(owed), money(settled), money(due), status);
	}

	private static String money(BigDecimal value) {
		return value.setScale(2).toPlainString();
	}
}
