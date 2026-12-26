package com.spendid.sharedevents;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.spendid.accounts.api.PostingAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.sharedevents.EventModels.*;
import com.spendid.transactions.api.EventLedger;
import com.spendid.transactions.api.EventLedger.Payment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class ExpenseService {
	private final JdbcTemplate db;
	private final EventService events;
	private final CurrentOwner owner;
	private final CommandLog commands;
	private final PostingAccounts accounts;
	private final EventLedger ledger;

	ExpenseService(JdbcTemplate db, EventService events, CurrentOwner owner, CommandLog commands,
			PostingAccounts accounts, EventLedger ledger) {
		this.db = db;
		this.events = events;
		this.owner = owner;
		this.commands = commands;
		this.accounts = accounts;
		this.ledger = ledger;
	}

	@Transactional
	public Result record(UUID event, UUID key, RecordExpense body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.RECORD_EVENT_EXPENSE, key, id, List.of(event, body), fingerprint -> {
			var roster = events.get(event).participants();
			var payer = roster.stream().filter(p -> p.id().equals(body.payerId())).findFirst()
					.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown event payer"));
			boolean paid = payer.type().equals("OWNER");
			if (paid != (body.accountId() != null) || body.effectiveDate().getYear() < 1
					|| body.effectiveDate().isAfter(owner.today())) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payer account or expense date");
			}
			var split = ExpenseSplitter.calculate(roster, body.split());
			var total = new BigDecimal(split.amount());
			var own = BigDecimal.ZERO;
			var sum = BigDecimal.ZERO;
			for (var allocation : split.allocations()) {
				var amount = new BigDecimal(allocation.amount());
				sum = sum.add(amount);
				if (allocation.participantId().equals(roster.getFirst().id())) {
					own = amount;
				}
			}
			if (sum.compareTo(total) != 0) {
				throw new IllegalStateException("Unbalanced event allocations");
			}
			if (own.signum() == 0 && body.categoryId() != null) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only an owner share can have a category");
			}
			var description = body.description().strip();
			boolean post = paid || own.signum() > 0;
			if (post) {
				var asset = body.accountId() == null ? null : accounts.lockAsset(body.accountId(), body.effectiveDate());
				ledger.postEvent(new Payment(id, body.effectiveDate(), description, total, own, asset, body.categoryId()),
						key, fingerprint);
			}
			db.update("""
					insert into event_expenses(id,user_id,event_id,payer_id,effective_date,description,amount,
						method,financial_transaction_id) values (?,?,?,?,?,?,?,?,?)
					""", id, user, event, payer.id(), body.effectiveDate(), description, total, split.method().name(),
					post ? id : null);
			db.batchUpdate("""
					insert into event_expense_allocations(user_id,event_id,expense_id,participant_id,allocated_amount)
					values (?,?,?,?,?)
					""", split.allocations().stream().map(a -> new Object[]{user, event, id, a.participantId(),
							new BigDecimal(a.amount())}).toList());
		});
	}

	@Transactional
	public Result reverse(UUID event, UUID expense, UUID key, ReverseExpense body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.REVERSE_EVENT_EXPENSE, key, id, List.of(event, expense, body), fingerprint -> {
			events.lockPayments(event);
			var linked = db.queryForList("""
					select financial_transaction_id is not null from event_expenses
					where user_id=? and event_id=? and id=? for update
					""", Boolean.class, user, event, expense);
			if (linked.isEmpty()) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND);
			}
			if (Boolean.TRUE.equals(db.queryForObject("""
					select exists(select from event_expense_reversals where user_id=? and expense_id=?)
					""", Boolean.class, user, expense))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Expense already reversed");
			}
			if (Boolean.TRUE.equals(db.queryForObject("""
					select exists(select from event_paid_shares where user_id=? and event_id=? and expense_id=?)
					""", Boolean.class, user, event, expense))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Reverse linked payments first");
			}
			if (linked.getFirst()) {
				ledger.reverseEvent(expense, id, body.reason(), fingerprint);
			}
			db.update("""
					insert into event_expense_reversals(id,user_id,event_id,expense_id,reason,financial_transaction_id)
					values (?,?,?,?,?,?)
					""", id, user, event, expense, body.reason().strip(), linked.getFirst() ? id : null);
		});
	}

	@Transactional(readOnly = true)
	public List<Expense> list(UUID event) {
		events.get(event);
		return db.query("""
				select e.*,a.participant_id,a.allocated_amount,r.id reversed_by,r.reason
				from event_expenses e join event_expense_allocations a
				  on (a.user_id,a.event_id,a.expense_id)=(e.user_id,e.event_id,e.id)
				join event_participants p on (p.user_id,p.event_id,p.id)=(a.user_id,a.event_id,a.participant_id)
				left join event_expense_reversals r on (r.user_id,r.expense_id)=(e.user_id,e.id)
				where e.user_id=? and e.event_id=?
				order by e.effective_date desc,e.created_at desc,e.id,p.position
				""", rs -> {
			List<Expense> result = new ArrayList<>();
			while (rs.next()) {
				var id = rs.getObject("id", UUID.class);
				if (result.isEmpty() || !result.getLast().id().equals(id)) {
					var split = new Split("INR", rs.getBigDecimal("amount").setScale(2).toPlainString(),
							Method.valueOf(rs.getString("method")), new ArrayList<>());
					result.add(new Expense(id, rs.getObject("payer_id", UUID.class),
							rs.getObject("effective_date", LocalDate.class), rs.getString("description"),
							rs.getObject("financial_transaction_id", UUID.class), rs.getObject("reversed_by", UUID.class),
							rs.getString("reason"), split));
				}
				result.getLast().split().allocations().add(new Allocation(rs.getObject("participant_id", UUID.class),
						rs.getBigDecimal("allocated_amount").setScale(2).toPlainString()));
			}
			return result;
		}, owner.requireId(), event);
	}
}
