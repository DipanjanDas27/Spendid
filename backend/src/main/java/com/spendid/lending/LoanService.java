package com.spendid.lending;

import static com.spendid.lending.LoanAmounts.parse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import com.spendid.accounts.api.PostingAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.lending.LoanModels.*;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.LoanLedger;
import com.spendid.transactions.api.LoanLedger.Direction;
import com.spendid.transactions.api.LoanLedger.Movement;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class LoanService {
	private final CurrentOwner owner;
	private final JdbcTemplate db;
	private final CommandLog commands;
	private final PostingAccounts accounts;
	private final LoanLedger ledger;

	LoanService(CurrentOwner owner, JdbcTemplate db, CommandLog commands, PostingAccounts accounts, LoanLedger ledger) {
		this.owner = owner;
		this.db = db;
		this.commands = commands;
		this.accounts = accounts;
		this.ledger = ledger;
	}

	@Transactional
	public Result create(UUID key, Create body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.CREATE_LOAN, key, id, body, fingerprint -> {
			var principal = parse(body.principal());
			if (principal.signum() == 0 || (body.partyId() == null) == (body.counterpartyName() == null)) {
				throw invalid("Provide positive principal and either a new name or an existing party ID");
			}
			var asset = accounts.lockAsset(body.accountId(), body.issueDate());
			var party = body.partyId();
			if (party == null) {
				var name = body.counterpartyName();
				if (name == null || name.isBlank()) {
					throw invalid("Counterparty name is required");
				}
				party = UUID.randomUUID();
				db.update("insert into loan_parties(id,user_id,name) values (?,?,?)", party, user, name.strip());
			} else if (db.queryForList("select id from loan_parties where user_id=? and id=?",
					UUID.class, user, party).isEmpty()) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND);
			}
			ledger.postLoan(new Movement(id, body.direction(), false, asset, body.issueDate(), principal, BigDecimal.ZERO),
					key, fingerprint);
			db.update("""
					insert into loans(id,user_id,party_id,direction,principal_amount,issue_date) values (?,?,?,?,?,?)
					""", id, user, party, body.direction().name(), principal, body.issueDate());
			if (body.schedule() != null) {
				saveSchedule(user, id, principal, body.issueDate(), body.schedule());
			}
		});
	}

	private record LockedLoan(Direction direction, LocalDate issued) {}

	private LockedLoan lock(UUID user, UUID loan) {
		return db.query("""
				select direction,issue_date from loans where user_id=? and id=? for no key update
				""", (rs, row) -> new LockedLoan(Direction.valueOf(rs.getString(1)), rs.getObject(2,LocalDate.class)),
				user, loan).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@Transactional
	public Result repay(UUID loan, UUID key, Repay body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.REPAY_LOAN, key, id, List.of(loan, body), fingerprint -> {
			var original = lock(user, loan);
			var principal = parse(body.principal());
			var interest = parse(body.interest());
			var total = principal.add(interest);
			if (total.signum() == 0 || total.precision() > 17 || body.repaymentDate().isBefore(original.issued())) {
				throw invalid("Invalid payment amount or date");
			}
			checkOutstanding(user, loan, principal);
			var asset = accounts.lockAsset(body.accountId(), body.repaymentDate());
			ledger.postLoan(new Movement(id, original.direction(), true, asset, body.repaymentDate(), principal, interest),
					key, fingerprint);
			db.update("""
					insert into loan_repayments(id,user_id,loan_id,principal_amount,interest_amount,repayment_date)
					values (?,?,?,?,?,?)
					""", id, user, loan, principal, interest, body.repaymentDate());
		});
	}

	private void checkOutstanding(UUID user, UUID loan, BigDecimal principal) {
		// A separate statement after locking sees any repayment that committed while we waited.
		var remaining = db.queryForObject("select outstanding from loan_totals where user_id=? and loan_id=?",
				BigDecimal.class, user, loan);
		if (remaining == null || principal.compareTo(remaining) > 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment exceeds outstanding principal");
		}
	}

	@Transactional
	public Result schedule(UUID id, UUID key, Schedule body) {
		var user = owner.requireId();
		return commands.execute(Operation.SCHEDULE_LOAN, key, id, List.of(id, body), ignored -> {
			var loan = lock(user, id);
			if (Boolean.TRUE.equals(db.queryForObject("""
					select exists(select from loan_installments where user_id=? and loan_id=?)
					""", Boolean.class, user, id))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Principal schedule already set");
			}
			var principal = db.queryForObject("select principal_amount from loans where user_id=? and id=?",
					BigDecimal.class, user, id);
			saveSchedule(user, id, principal, loan.issued(), body);
		});
	}

	private void saveSchedule(UUID user, UUID id, BigDecimal principal, LocalDate issued, Schedule schedule) {
		var dates = new TreeMap<LocalDate, BigDecimal>();
		if (schedule.installments() == null) {
			if (schedule.dueDate() == null) {
				throw invalid("Provide a due date or installments");
			}
			dates.put(schedule.dueDate(), principal);
		} else {
			var total = BigDecimal.ZERO;
			for (var due : schedule.installments()) {
				var amount = parse(due.principal());
				if (amount.signum() == 0 || dates.put(due.dueDate(), amount) != null) {
					throw invalid("Use positive installments with distinct dates");
				}
				total = total.add(amount);
			}
			if (total.compareTo(principal) != 0) {
				throw invalid("Installments must cover the original principal exactly");
			}
			if (schedule.dueDate() != null && !schedule.dueDate().equals(dates.lastKey())) {
				throw invalid("Final due date must match the last installment");
			}
		}
		if (dates.firstKey().isBefore(issued)) {
			throw invalid("Due date precedes loan issue");
		}
		db.batchUpdate("""
				insert into loan_installments(user_id,loan_id,due_date,principal_amount) values (?,?,?,?)
				""", dates.entrySet().stream().map(e -> new Object[]{user,id,e.getKey(),e.getValue()}).toList());
	}

	private static ResponseStatusException invalid(String message) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
	}
}
