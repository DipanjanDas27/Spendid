package com.spendid.reporting;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.spendid.transactions.api.ReportLedger;
import com.spendid.transactions.api.TransactionQueries;
import com.spendid.virtualfunds.api.FundSummary;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/reports")
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
class ReportController {
	private final ReportLedger ledger;
	private final TransactionQueries queries;
	private final FundSummary funds;

	ReportController(ReportLedger ledger, TransactionQueries queries, FundSummary funds) {
		this.ledger = ledger;
		this.queries = queries;
		this.funds = funds;
	}

	enum Period { DAY, MONTH, YEAR }
	record Summary(LocalDate from, LocalDate to, TransactionQueries.CashFlow flow, List<ReportLedger.Category> categories) {}
	record Comparison(Summary selected, Summary previous, Map<String,String> currentBalances, String currentAllocated) {}

	@GetMapping
	Comparison compare(@RequestParam LocalDate date, @RequestParam Period period) {
		if (date.getYear()<2 || date.getYear()>9998) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		var start = switch (period) {
			case DAY -> date;
			case MONTH -> date.withDayOfMonth(1);
			case YEAR -> date.withDayOfYear(1);
		};
		var unit = switch (period) {
			case DAY -> java.time.temporal.ChronoUnit.DAYS;
			case MONTH -> java.time.temporal.ChronoUnit.MONTHS;
			case YEAR -> java.time.temporal.ChronoUnit.YEARS;
		};
		return new Comparison(summary(start,start.plus(1,unit).minusDays(1)),
				summary(start.minus(1,unit),start.minusDays(1)),ledger.positions(),funds.allocated());
	}

	private Summary summary(LocalDate from, LocalDate to) {
		return new Summary(from,to,queries.cashFlow(new TransactionQueries.Scope(from,to,null)),ledger.categories(from,to));
	}
}
