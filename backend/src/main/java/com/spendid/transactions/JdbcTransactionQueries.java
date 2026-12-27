package com.spendid.transactions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.TransactionQueries;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class JdbcTransactionQueries implements TransactionQueries {
	private final NamedParameterJdbcTemplate db;
	private final CurrentOwner owner;

	JdbcTransactionQueries(NamedParameterJdbcTemplate db, CurrentOwner owner) {
		this.db = db;
		this.owner = owner;
	}

	private MapSqlParameterSource parameters(Scope scope) {
		return new MapSqlParameterSource("user", owner.requireId())
				.addValue("start", scope.from()).addValue("endDate", scope.to()).addValue("asset", scope.asset());
	}

	private static final String PERIOD = """
			where t.user_id=:user
			  and (cast(:start as date) is null or t.effective_date>=:start)
			  and (cast(:endDate as date) is null or t.effective_date<=:endDate)
			""";

	@Override
	public History history(Scope scope, Map<UUID, UUID> accountIds, @Nullable UUID id, @Nullable Kind kind,
			@Nullable UUID category, @Nullable UUID payee, int limit, int offset) {
		var params = parameters(scope).addValue("id", id).addValue("kind", kind == null ? null : kind.name())
				.addValue("category", category).addValue("payee", payee).addValue("size", limit + 1).addValue("skip", offset);
		// Page headers before joining splits. Account and category may match different lines.
		return db.query("""
				with page as (
				    select t.* from financial_transactions t
				""" + PERIOD + """
				      and (cast(:id as uuid) is null or t.id=:id)
				      and (cast(:kind as text) is null or t.kind=:kind)
				      and (cast(:payee as uuid) is null or t.payee_id=:payee)
				      and (cast(:asset as uuid) is null or exists (
				          select from journal_lines l where l.user_id=t.user_id and l.journal_entry_id=t.id
				          and l.ledger_account_id=:asset))
				      and (cast(:category as uuid) is null or exists (
				          select from journal_lines l where l.user_id=t.user_id and l.journal_entry_id=t.id
				          and l.category_id=:category))
				    order by t.effective_date desc,t.created_at desc,t.id limit :size offset :skip
				)
				select p.*,r.id reversed_by,c.id replaced_by,a.kind ledger_kind,l.ledger_account_id,l.category_id,
				       l.debit_amount,l.credit_amount,sum(l.debit_amount) over(partition by p.id) total
				from page p
				join journal_lines l on (l.user_id,l.journal_entry_id)=(p.user_id,p.id)
				join ledger_accounts a on (a.user_id,a.id)=(l.user_id,l.ledger_account_id)
				left join financial_transactions r on (r.user_id,r.reversal_of)=(p.user_id,p.id)
				left join financial_transactions c on (c.user_id,c.replaces)=(p.user_id,p.id)
				order by p.effective_date desc,p.created_at desc,p.id,l.line_number
				""", params, rs -> {
			List<Entry> entries = new ArrayList<>();
			List<Line> lines = new ArrayList<>();
			while (rs.next()) {
				var current = rs.getObject("id", UUID.class);
				if (entries.isEmpty() || !entries.getLast().id().equals(current)) {
					if (entries.size() == limit) {
						return new History(entries, true);
					}
					lines = new ArrayList<>();
					entries.add(new Entry(current, Kind.valueOf(rs.getString("kind")),
							rs.getObject("effective_date", LocalDate.class), rs.getTimestamp("created_at").toInstant(),
							rs.getString("description"), "INR", money(rs.getBigDecimal("total")),
							rs.getObject("payee_id", UUID.class), rs.getObject("refund_of", UUID.class),
							rs.getObject("reversal_of", UUID.class), rs.getObject("reversed_by", UUID.class),
							rs.getObject("replaces", UUID.class), rs.getObject("replaced_by", UUID.class), lines));
				}
				lines.add(new Line(rs.getString("ledger_kind"), accountIds.get(rs.getObject("ledger_account_id", UUID.class)),
						rs.getObject("category_id", UUID.class), money(rs.getBigDecimal("debit_amount")),
						money(rs.getBigDecimal("credit_amount"))));
			}
			return new History(entries, false);
		});
	}

	@Override
	public CashFlow cashFlow(Scope scope) {
		// Cash uses asset legs, while personal expense uses only expense debits.
		return db.queryForObject("""
				select coalesce(sum(l.credit_amount) filter(where a.kind in ('LOAN_RECEIVABLE','LOAN_PAYABLE')),0) principal_in,
				       coalesce(sum(l.debit_amount) filter(where a.kind in ('LOAN_RECEIVABLE','LOAN_PAYABLE')),0) principal_out,
				       coalesce(sum(l.credit_amount) filter(where t.kind='LOAN_REPAYMENT' and a.kind='GENERAL_INCOME'),0) interest_in,
				       coalesce(sum(l.debit_amount) filter(where t.kind='LOAN_REPAYMENT' and a.kind='GENERAL_EXPENSE'),0) interest_out,
				       coalesce(sum(l.debit_amount) filter(where t.kind='INCOME'),0) income,
				       coalesce(sum(l.debit_amount) filter(where t.kind='EVENT_SETTLEMENT'
				           and a.kind in ('BANK','CASH')),0) collections,
				       coalesce(sum(l.credit_amount) filter(where t.kind='EVENT_SETTLEMENT'
				           and a.kind in ('BANK','CASH')),0) contributions,
				       coalesce(sum(l.credit_amount) filter(where t.kind in ('EXPENSE','EVENT_EXPENSE')
				           and a.kind in ('BANK','CASH')),0) spent,
				       coalesce(sum(l.credit_amount) filter(where t.kind='EVENT_EXPENSE'
				           and a.kind in ('BANK','CASH')),0) event_payments,
				       coalesce(sum(l.debit_amount) filter(where t.kind='EVENT_EXPENSE'
				           and a.kind='GENERAL_EXPENSE'),0) event_share,
				       coalesce(sum(l.debit_amount) filter(where a.kind='GENERAL_EXPENSE'
				           and t.kind in ('EXPENSE','EVENT_EXPENSE')),0) personal,
				       coalesce(sum(l.debit_amount) filter(where t.kind='REFUND'),0) refunds,
				       coalesce(sum(l.debit_amount) filter(where t.kind='TRANSFER'),0) incoming,
				       coalesce(sum(l.credit_amount) filter(where t.kind='TRANSFER'),0) outgoing
				from financial_transactions t
				join journal_lines l on (l.user_id,l.journal_entry_id)=(t.user_id,t.id)
				join ledger_accounts a on (a.user_id,a.id)=(l.user_id,l.ledger_account_id)
				""" + PERIOD + """
				  and (cast(:asset as uuid) is null or exists (
				      select from journal_lines x where x.user_id=t.user_id and x.journal_entry_id=t.id
				      and x.ledger_account_id=:asset))
				  and (t.kind<>'TRANSFER' or cast(:asset as uuid) is null or l.ledger_account_id=:asset)
				  and t.kind in ('INCOME','EXPENSE','REFUND','TRANSFER','EVENT_EXPENSE','EVENT_SETTLEMENT','LOAN_ORIGINATION','LOAN_REPAYMENT')
				  and not exists (select from financial_transactions r where r.user_id=t.user_id and r.reversal_of=t.id)
				""", parameters(scope), (rs, row) -> {
			var principalIn = rs.getBigDecimal("principal_in");
			var principalOut = rs.getBigDecimal("principal_out");
			var interestIn = rs.getBigDecimal("interest_in");
			var interestOut = rs.getBigDecimal("interest_out");
			var income = rs.getBigDecimal("income").add(interestIn);
			var spent = rs.getBigDecimal("spent");
			var refunds = rs.getBigDecimal("refunds");
			var collections = rs.getBigDecimal("collections");
			var contributions = rs.getBigDecimal("contributions");
			var inflow = income.add(refunds).add(collections).add(principalIn);
			var outflow = spent.add(contributions).add(principalOut).add(interestOut);
			return new CashFlow("INR", money(inflow), money(outflow), money(inflow.subtract(outflow)),
					money(income), money(rs.getBigDecimal("personal").add(interestOut).subtract(refunds)), money(refunds),
					money(rs.getBigDecimal("incoming")), money(rs.getBigDecimal("outgoing")),
					money(rs.getBigDecimal("event_payments")), money(rs.getBigDecimal("event_share")),
					money(contributions), money(collections), money(principalIn), money(principalOut),
					money(interestIn), money(interestOut));
		});
	}

	private static String money(BigDecimal value) {
		return value.setScale(2).toPlainString();
	}
}
