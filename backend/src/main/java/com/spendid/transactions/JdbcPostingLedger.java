package com.spendid.transactions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.Correction;
import com.spendid.transactions.api.EventLedger;
import com.spendid.transactions.api.LoanLedger;
import com.spendid.transactions.api.ManualPosting;
import com.spendid.transactions.api.Refund;
import com.spendid.transactions.api.Transfer;
import com.spendid.transactions.api.PostingLedger;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Service
class JdbcPostingLedger implements PostingLedger, EventLedger, LoanLedger {
	private final JdbcTemplate db;
	private final CurrentOwner owner;

	JdbcPostingLedger(JdbcTemplate db, CurrentOwner owner) {
		this.db = db;
		this.owner = owner;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void post(UUID id, UUID asset, ManualPosting request, UUID key, byte[] fingerprint, @Nullable UUID replaces) {
		var user = owner.requireId();
		var kind = request.kind().name();
		var total = amount(request.amount());
		var amounts = request.splits().stream().map(split -> amount(split.amount())).toList();
		if (total.compareTo(sum(amounts)) != 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Splits must equal the transaction amount");
		}
		if (request.payeeId() != null) {
			requireActive("select is_active from payees where user_id=? and id=? for share", user, request.payeeId());
		}
		for (var split : request.splits()) {
			if (split.categoryId() != null) {
				requireActive("select is_active and kind=? from categories where user_id=? and id=? for share",
						kind, user, split.categoryId());
			}
		}
		var general = db.queryForObject("select id from ledger_accounts where user_id=? and kind=?",
				UUID.class, user, "GENERAL_" + kind);
		startJournal(id, user, kind, request.effectiveDate(), request.description(), request.payeeId(), key, fingerprint, replaces);
		boolean income = request.kind() == ManualPosting.Kind.INCOME;
		line(user, id, 1, asset, null, income, total);
		for (int i = 0; i < amounts.size(); i++) {
			line(user, id, i + 2, general, request.splits().get(i).categoryId(), !income, amounts.get(i));
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void transfer(UUID id, UUID source, UUID destination, Transfer request, UUID key, byte[] fingerprint, @Nullable UUID replaces) {
		var user = owner.requireId();
		var total = amount(request.amount());
		startJournal(id, user, "TRANSFER", request.effectiveDate(), request.description(), null, key, fingerprint, replaces);
		line(user, id, 1, destination, null, true, total);
		line(user, id, 2, source, null, false, total);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void reverse(UUID original, UUID inverse, UUID result, Correction request, UUID key, byte[] fingerprint) {
		var user = owner.requireId();
		var kinds = db.queryForList("""
				select kind from financial_transactions where user_id=? and id=? for update
				""", String.class, user, original);
		if (kinds.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		// Read again after acquiring the lock so a competing commit is visible.
		if (kinds.getFirst().equals("REVERSAL") || Boolean.TRUE.equals(db.queryForObject("""
				select exists(select from financial_transactions where user_id=? and reversal_of=?)
				""", Boolean.class, user, original))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Transaction cannot be reversed again");
		}
		if (kinds.getFirst().equals("EXPENSE") && Boolean.TRUE.equals(db.queryForObject(
				"select has_active_refunds(?,?)", Boolean.class, user, original))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Reverse active merchant refunds first");
		}
		if (request.action() == Correction.Action.REPLACE
				&& kinds.getFirst().equals("OPENING") != (request.openingBalance() != null)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Opening corrections must preserve the account");
		}
		if (kinds.getFirst().equals("LOAN_ORIGINATION") || kinds.getFirst().equals("LOAN_REPAYMENT")) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Loan corrections are unavailable");
		}
		if (kinds.getFirst().equals("EVENT_EXPENSE") || kinds.getFirst().equals("EVENT_SETTLEMENT")) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Reverse this entry through its event");
		}
		copyInverse(user, original, inverse, request.reason(), key, fingerprint);
		if (request.openingBalance() != null) {
			var total = amount(request.openingBalance());
			// Account creation has its own key scope. Use the inverse UUID for the new opening.
			db.update("""
					insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
						idempotency_key,request_fingerprint,opening_account_id,replaces)
					select ?,user_id,user_id,'OPENING',effective_date,'Corrected opening balance',?,?,opening_account_id,id
					from financial_transactions where user_id=? and id=?
					""", result, inverse, fingerprint, user, original);
			db.update("insert into journal_entries(id,user_id) values (?,?)", result, user);
			db.update("""
					insert into journal_lines(id,user_id,journal_entry_id,line_number,ledger_account_id,
						debit_amount,credit_amount)
					select gen_random_uuid(),user_id,?,line_number,ledger_account_id,
						case when debit_amount > 0 then ? else 0 end, case when credit_amount > 0 then ? else 0 end
					from journal_lines where user_id=? and journal_entry_id=?
					""", result, total, total, user, original);
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void reverseEvent(UUID original, UUID inverse, String reason, byte[] fingerprint) {
		// Event commands have a separate retry scope from personal reversals.
		copyInverse(owner.requireId(), original, inverse, reason, inverse, fingerprint);
	}

	private void copyInverse(UUID user, UUID original, UUID inverse, String reason, UUID key, byte[] fingerprint) {
		db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
					idempotency_key,request_fingerprint,reversal_of,payee_id)
				select ?,user_id,user_id,'REVERSAL',effective_date,?,?,?,id,payee_id
				from financial_transactions where user_id=? and id=?
				""", inverse, reason.strip(), key, fingerprint, user, original);
		db.update("insert into journal_entries(id,user_id) values (?,?)", inverse, user);
		int copied = db.update("""
				insert into journal_lines(id,user_id,journal_entry_id,line_number,ledger_account_id,
					category_id,debit_amount,credit_amount)
				select gen_random_uuid(),user_id,?,line_number,ledger_account_id,category_id,credit_amount,debit_amount
				from journal_lines where user_id=? and journal_entry_id=?
				""", inverse, user, original);
		if (copied < 2) {
			throw new IllegalStateException("Incomplete original journal");
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void lockExpense(UUID expense) {
		var kinds = db.queryForList("""
				select kind from financial_transactions where user_id=? and id=? for no key update
				""", String.class, owner.requireId(), expense);
		if (kinds.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		if (!kinds.getFirst().equals("EXPENSE")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refunds require an expense");
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void refund(UUID id, UUID asset, Refund request, UUID key, byte[] fingerprint, @Nullable UUID replaces) {
		var user = owner.requireId();
		var expense = request.expenseId();
		var total = amount(request.amount());
		var amounts = request.splits().stream().map(split -> amount(split.amount())).toList();
		if (total.compareTo(sum(amounts)) != 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refund splits must equal the amount received");
		}
		// Read after the expense lock so a concurrent refund is visible. Include archived categories.
		var remaining = new HashMap<UUID, BigDecimal>();
		db.query("select category_id, remaining from refundable_amounts(?,?)", rs -> {
			remaining.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2));
		}, user, expense);
		for (int i = 0; i < amounts.size(); i++) {
			var category = request.splits().get(i).categoryId();
			var left = remaining.getOrDefault(category, BigDecimal.ZERO).subtract(amounts.get(i));
			if (left.signum() < 0) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Refund exceeds remaining category amount");
			}
			remaining.put(category, left);
		}
		var description = request.description();
		int inserted = db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
					idempotency_key,request_fingerprint,payee_id,refund_of,replaces)
				select ?,user_id,user_id,'REFUND',?,?,?,?,payee_id,id,?
				from financial_transactions where user_id=? and id=? and kind='EXPENSE' and effective_date<=?
				""", id, request.effectiveDate(), description == null || description.isBlank() ? "Merchant refund" : description.strip(),
				key, fingerprint, replaces, user, expense, request.effectiveDate());
		if (inserted != 1) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refund predates expense");
		}
		db.update("insert into journal_entries(id,user_id) values (?,?)", id, user);
		var general = db.queryForObject("select id from ledger_accounts where user_id=? and kind='GENERAL_EXPENSE'",
				UUID.class, user);
		line(user, id, 1, asset, null, true, total);
		for (int i = 0; i < amounts.size(); i++) {
			line(user, id, i + 2, general, request.splits().get(i).categoryId(), false, amounts.get(i));
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void postEvent(Payment payment, UUID key, byte[] fingerprint) {
		var user = owner.requireId();
		var share = payment.ownerShare();
		var others = payment.total().subtract(share);
		boolean paid = payment.payingAsset() != null;
		if (payment.total().signum() <= 0 || share.signum() < 0 || others.signum() < 0
				|| (!paid && share.signum() == 0)) {
			throw new IllegalArgumentException("Invalid event journal");
		}
		if (payment.categoryId() != null) {
			requireActive("select is_active and kind='EXPENSE' from categories where user_id=? and id=? for share",
					user, payment.categoryId());
		}
		var id = payment.id();
		startJournal(id, user, "EVENT_EXPENSE", payment.date(), payment.description(), null, key, fingerprint, null);
		int number = 1;
		if (share.signum() > 0) {
			line(user, id, number++, systemAccount(user, "GENERAL_EXPENSE"), payment.categoryId(), true, share);
		}
		if (paid && others.signum() > 0) {
			line(user, id, number++, systemAccount(user, "EVENT_RECEIVABLE"), null, true, others);
		}
		if (payment.payingAsset() != null) {
			line(user, id, number, payment.payingAsset(), null, false, payment.total());
		} else {
			line(user, id, number, systemAccount(user, "EVENT_PAYABLE"), null, false, share);
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void settle(Settlement settlement, UUID key, byte[] fingerprint) {
		var user = owner.requireId();
		var id = settlement.id();
		boolean incoming = settlement.incoming();
		var amount = settlement.amount();
		if (amount.signum() <= 0 || amount.scale() > 2) {
			throw new IllegalArgumentException("Invalid event settlement");
		}
		startJournal(id, user, "EVENT_SETTLEMENT", settlement.date(),
				incoming ? "Event collection" : "Event contribution", null, key, fingerprint, null);
		var control = systemAccount(user, incoming ? "EVENT_RECEIVABLE" : "EVENT_PAYABLE");
		line(user, id, 1, settlement.asset(), null, incoming, amount);
		line(user, id, 2, control, null, !incoming, amount);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void postLoan(Movement movement, UUID key, byte[] fingerprint) {
		var principal = movement.principal();
		var interest = movement.interest();
		var total = principal.add(interest);
		if (principal.signum() < 0 || interest.signum() < 0 || total.signum() <= 0
				|| total.scale() > 2 || total.precision() - total.scale() > 15
				|| (!movement.repayment() && interest.signum() != 0)) {
			throw new IllegalArgumentException("Invalid loan movement");
		}
		var user = owner.requireId();
		var id = movement.id();
		boolean lent = movement.direction() == Direction.LENT;
		boolean incoming = lent == movement.repayment();
		var kind = movement.repayment() ? "LOAN_REPAYMENT" : "LOAN_ORIGINATION";
		var description = movement.repayment() ? (lent ? "Loan payment received" : "Loan payment made")
				: (lent ? "Money lent" : "Money borrowed");
		startJournal(id, user, kind, movement.date(), description, null, key, fingerprint, null);
		line(user, id, 1, movement.asset(), null, incoming, total);
		int number = 2;
		if (principal.signum() > 0) {
			var control = systemAccount(user, lent ? "LOAN_RECEIVABLE" : "LOAN_PAYABLE");
			line(user, id, number++, control, null, !incoming, principal);
		}
		if (interest.signum() > 0) {
			var account = systemAccount(user, lent ? "GENERAL_INCOME" : "GENERAL_EXPENSE");
			line(user, id, number, account, null, !incoming, interest);
		}
	}

	private UUID systemAccount(UUID user, String kind) {
		// A participant can owe money before creating their first bank or cash account.
		db.update("""
				insert into ledger_accounts(id,user_id,code,kind) values (gen_random_uuid(),?,?,?)
				on conflict do nothing
				""", user, kind, kind);
		return db.queryForObject("select id from ledger_accounts where user_id=? and kind=?", UUID.class, user, kind);
	}

	private void startJournal(UUID id, UUID user, String kind, LocalDate date, @Nullable String description,
			@Nullable UUID payee, UUID key, byte[] fingerprint, @Nullable UUID replaces) {
		db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
					idempotency_key,request_fingerprint,payee_id,replaces) values (?,?,?,?,?,?,?,?,?,?)
				""", id, user, user, kind, date,
				description == null || description.isBlank() ? kind : description.strip(), key, fingerprint, payee, replaces);
		db.update("insert into journal_entries(id,user_id) values (?,?)", id, user);
	}

	private void requireActive(String sql, Object... args) {
		var results = db.queryForList(sql, Boolean.class, args);
		if (results.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		if (!results.getFirst()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Inactive or incompatible classification");
		}
	}

	private static BigDecimal sum(List<BigDecimal> amounts) {
		var total = BigDecimal.ZERO;
		for (var amount : amounts) {
			total = total.add(amount);
		}
		return total;
	}

	private static BigDecimal amount(JsonNode value) {
		if (value.isString() && value.asString().matches("[0-9]{1,15}([.][0-9]{1,2})?")) {
			var parsed = new BigDecimal(value.asString());
			if (parsed.signum() > 0) {
				return parsed;
			}
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a positive INR decimal string");
	}

	private void line(UUID user, UUID id, int number, UUID account, @Nullable UUID category,
			boolean debit, BigDecimal amount) {
		db.update("""
				insert into journal_lines(id,user_id,journal_entry_id,line_number,ledger_account_id,
					category_id,debit_amount,credit_amount) values (gen_random_uuid(),?,?,?,?,?,?,?)
				""", user, id, number, account, category, debit ? amount : BigDecimal.ZERO, debit ? BigDecimal.ZERO : amount);
	}
}
