package com.spendid.sharedevents;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import com.spendid.accounts.api.PostingAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.sharedevents.SettlementModels.*;
import com.spendid.transactions.api.EventLedger;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Service
class SettlementService {
	private final JdbcTemplate db;
	private final EventService events;
	private final CurrentOwner owner;
	private final CommandLog commands;
	private final PostingAccounts accounts;
	private final EventLedger ledger;

	SettlementService(JdbcTemplate db, EventService events, CurrentOwner owner, CommandLog commands,
			PostingAccounts accounts, EventLedger ledger) {
		this.db = db;
		this.events = events;
		this.owner = owner;
		this.commands = commands;
		this.accounts = accounts;
		this.ledger = ledger;
	}

	@Transactional
	public Result record(UUID event, UUID key, Payment payment) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.SETTLE_EVENT, key, id, List.of(event, payment), fingerprint -> {
			events.lockPayments(event);
			var self = events.get(event).participants().getFirst().id();
			boolean incoming = self.equals(payment.payeeId());
			boolean linked = incoming || self.equals(payment.payerId());
			if (payment.payerId().equals(payment.payeeId()) || linked != (payment.accountId() != null)
					|| payment.effectiveDate().isAfter(owner.today()) || payment.effectiveDate().getYear() < 1) {
				throw invalid("Invalid payment parties, account or date");
			}

			var total = amount(payment.amount());
			var amounts = new LinkedHashMap<UUID, BigDecimal>();
			var sum = BigDecimal.ZERO;
			for (var part : payment.allocations()) {
				var value = amount(part.amount());
				if (amounts.put(part.expenseId(), value) != null) {
					throw invalid("Each expense may appear only once");
				}
				sum = sum.add(value);
			}
			if (sum.compareTo(total) != 0) {
				throw invalid("Allocations must equal the payment");
			}
			var remaining = new java.util.HashMap<UUID, BigDecimal>();
			db.query("""
					select e.id,a.allocated_amount-coalesce(p.paid,0) remaining
					from event_expenses e join event_expense_allocations a
					  on (a.user_id,a.event_id,a.expense_id)=(e.user_id,e.event_id,e.id)
					left join event_paid_shares p on (p.user_id,p.event_id,p.expense_id,p.participant_id)
					  =(a.user_id,a.event_id,a.expense_id,a.participant_id)
					where e.user_id=? and e.event_id=? and e.payer_id=? and a.participant_id=?
					  and e.effective_date<=? and a.allocated_amount>0
					  and not exists (select from event_expense_reversals r where r.expense_id=e.id)
					""", rs -> {
				remaining.put(rs.getObject("id",UUID.class), rs.getBigDecimal("remaining"));
			}, user, event, payment.payeeId(), payment.payerId(), payment.effectiveDate());
			amounts.forEach((expense, value) -> {
				var due = remaining.get(expense);
				if (due == null) {
					throw invalid("No matching obligation on this date");
				}
				if (value.compareTo(due) > 0) {
					throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment exceeds outstanding share");
				}
			});

			if (payment.accountId() != null) {
				var asset = accounts.lockAsset(payment.accountId(), payment.effectiveDate());
				ledger.settle(new EventLedger.Settlement(id, payment.effectiveDate(), total, asset, incoming), key, fingerprint);
			}
			db.update("""
					insert into event_settlements(id,user_id,event_id,payer_id,payee_id,effective_date,amount,
						financial_transaction_id) values (?,?,?,?,?,?,?,?)
					""", id, user, event, payment.payerId(), payment.payeeId(), payment.effectiveDate(), total, linked ? id : null);
			db.batchUpdate("""
					insert into event_settlement_allocations(user_id,event_id,settlement_id,expense_id,amount)
					values (?,?,?,?,?)
					""", amounts.entrySet().stream().map(a -> new Object[]{user,event,id,a.getKey(),a.getValue()}).toList());
		});
	}

	@Transactional
	public Result reverse(UUID event, UUID payment, UUID key, Reversal body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.REVERSE_SETTLEMENT, key, id, List.of(event, payment, body), fingerprint -> {
			events.lockPayments(event);
			var linked = db.queryForList("""
					select financial_transaction_id is not null from event_settlements
					where user_id=? and event_id=? and id=?
					""", Boolean.class, user, event, payment);
			if (linked.isEmpty()) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND);
			}
			if (Boolean.TRUE.equals(db.queryForObject("""
					select exists(select from event_settlement_reversals where user_id=? and settlement_id=?)
					""", Boolean.class, user, payment))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment already reversed");
			}
			if (linked.getFirst()) {
				ledger.reverseEvent(payment, id, body.reason(), fingerprint);
			}
			db.update("""
					insert into event_settlement_reversals(id,user_id,event_id,settlement_id,reason,financial_transaction_id)
					values (?,?,?,?,?,?)
					""", id, user, event, payment, body.reason().strip(), linked.getFirst() ? id : null);
		});
	}

	@Transactional(readOnly = true)
	public List<Receipt> history(UUID event) {
		events.get(event);
		return db.query("""
				select s.*,a.expense_id,a.amount allocated,r.id reversed_by,r.reason
				from event_settlements s join event_settlement_allocations a
				  on (a.user_id,a.event_id,a.settlement_id)=(s.user_id,s.event_id,s.id)
				left join event_settlement_reversals r on (r.user_id,r.settlement_id)=(s.user_id,s.id)
				where s.user_id=? and s.event_id=? order by s.effective_date desc,s.created_at desc,s.id,a.expense_id
				""", rs -> {
			List<Receipt> result = new ArrayList<>();
			while (rs.next()) {
				var id = rs.getObject("id",UUID.class);
				if (result.isEmpty() || !id.equals(result.getLast().id())) {
					result.add(new Receipt(id, rs.getObject("payer_id",UUID.class), rs.getObject("payee_id",UUID.class),
							rs.getObject("effective_date",LocalDate.class), "INR", rs.getBigDecimal("amount").setScale(2).toPlainString(),
							rs.getObject("financial_transaction_id",UUID.class), rs.getObject("reversed_by",UUID.class),
							rs.getString("reason"), new ArrayList<>()));
				}
				result.getLast().allocations().add(new Allocation(rs.getObject("expense_id",UUID.class),
						rs.getBigDecimal("allocated").setScale(2).toPlainString()));
			}
			return result;
		}, owner.requireId(), event);
	}

	private static BigDecimal amount(JsonNode input) {
		if (input.isString() && input.asString().matches("[0-9]{1,15}([.][0-9]{1,2})?")) {
			var value = new BigDecimal(input.asString());
			if (value.signum() > 0) {
				return value;
			}
		}
		throw invalid("Expected a positive INR decimal string");
	}

	private static ResponseStatusException invalid(String detail) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
	}

	@Transactional(readOnly = true)
	public Summary summary(UUID event) {
		events.get(event);
		var summary = new SettlementSummary();
		db.query("""
				select e.id,e.payer_id,e.description,e.effective_date,e.amount,a.participant_id,
				       a.allocated_amount,coalesce(s.paid,0) settled
				from event_expenses e
				join event_expense_allocations a on (a.user_id,a.event_id,a.expense_id)=(e.user_id,e.event_id,e.id)
				join event_participants p on (p.user_id,p.event_id,p.id)=(a.user_id,a.event_id,a.participant_id)
				left join event_paid_shares s on (s.user_id,s.event_id,s.expense_id,s.participant_id)
				    =(a.user_id,a.event_id,a.expense_id,a.participant_id)
				where e.user_id=? and e.event_id=? and not exists (
				    select from event_expense_reversals r where r.user_id=e.user_id and r.expense_id=e.id)
				order by e.effective_date desc,e.created_at desc,e.id,p.position
				""", rs -> {
			summary.add(rs.getObject("id", UUID.class), rs.getObject("payer_id", UUID.class),
					rs.getString("description"), rs.getObject("effective_date", LocalDate.class),
					rs.getBigDecimal("amount"), rs.getObject("participant_id", UUID.class),
					rs.getBigDecimal("allocated_amount"), rs.getBigDecimal("settled"));
		}, owner.requireId(), event);
		return summary.result();
	}
}
