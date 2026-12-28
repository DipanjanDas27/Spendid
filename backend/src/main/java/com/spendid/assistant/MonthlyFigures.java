package com.spendid.assistant;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import com.spendid.transactions.api.TransactionQueries;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class MonthlyFigures {
	private final TransactionQueries queries;

	MonthlyFigures(TransactionQueries queries) {
		this.queries = queries;
	}

	record Comparison(String metric, String previous, String selected) {
		String highlight() {
			var change = new BigDecimal(selected).subtract(new BigDecimal(previous));
			if (change.signum() == 0) return metric + " stayed at INR " + selected + ".";
			return metric + (change.signum() > 0 ? " rose by " : " fell by ")
					+ "INR " + change.abs().toPlainString() + " compared with the previous month.";
		}
	}

	record Figures(String previousMonth, String selectedMonth, List<Comparison> totalsINR) {}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Figures compare(YearMonth month) {
		var previous = month.minusMonths(1);
		var a = flow(previous);
		var b = flow(month);
		return new Figures(previous.toString(), month.toString(), List.of(
				new Comparison("Income", a.income(), b.income()),
				new Comparison("Spending after refunds", a.expenses(), b.expenses()),
				new Comparison("Net cash flow", a.netCashFlow(), b.netCashFlow()),
				new Comparison("Refunds", a.refunds(), b.refunds()))
				.stream().filter(row -> !row.previous().equals(row.selected())).toList());
	}

	private TransactionQueries.CashFlow flow(YearMonth month) {
		return queries.cashFlow(new TransactionQueries.Scope(month.atDay(1), month.atEndOfMonth(), null));
	}
}
