package com.spendid.lending;

import static com.spendid.lending.LoanAmounts.money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.lending.LoanModels.*;
import com.spendid.transactions.api.LoanLedger.Direction;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class LoanQueries {
	private final CurrentOwner owner;
	private final JdbcTemplate db;

	LoanQueries(CurrentOwner owner, JdbcTemplate db) {
		this.owner = owner;
		this.db = db;
	}

	// Group installments before joining loans so neither principal nor interest is multiplied.
	private static final String POSITIONS = """
			with plan as (
			    select user_id,loan_id,max(due_date) due_date,
			           min(due_date) filter(where remaining>0) next_due,
			           sum(remaining) filter(where due_date<?) overdue
			    from loan_installment_balances where user_id=? group by user_id,loan_id
			), positions as (
			    select l.id,l.party_id,p.name,l.direction,l.issue_date,l.principal_amount,
			           t.principal_paid,t.interest_paid,t.outstanding,d.due_date,d.next_due,
			           coalesce(d.overdue,0) overdue
			    from loans l join loan_parties p on (p.user_id,p.id)=(l.user_id,l.party_id)
			    join loan_totals t on (t.user_id,t.loan_id)=(l.user_id,l.id)
			    left join plan d on (d.user_id,d.loan_id)=(l.user_id,l.id)
			    where l.user_id=?
			)
			""";

	public List<Loan> list() {
		return load(null, owner.today());
	}

	private List<Loan> load(@Nullable UUID id, LocalDate today) {
		var user = owner.requireId();
		return db.query(POSITIONS + """
				select * from positions where (?::uuid is null or id=?) order by issue_date desc,id
				""", (rs, row) -> {
			var outstanding = rs.getBigDecimal("outstanding");
			var overdue = rs.getBigDecimal("overdue");
			var status = outstanding.signum() == 0 ? "PRINCIPAL_REPAID" : overdue.signum() > 0 ? "OVERDUE" : "ACTIVE";
			return new Loan(rs.getObject("id",UUID.class),rs.getObject("party_id",UUID.class),rs.getString("name"),
					Direction.valueOf(rs.getString("direction")), "INR", rs.getObject("issue_date",LocalDate.class),
					rs.getObject("due_date",LocalDate.class),rs.getObject("next_due",LocalDate.class),
					money(rs.getBigDecimal("principal_amount")),money(rs.getBigDecimal("principal_paid")),
					money(rs.getBigDecimal("interest_paid")),money(outstanding),money(overdue),status);
		}, today,user,user,id,id);
	}

	public Detail detail(UUID id) {
		var user = owner.requireId();
		var today = owner.today();
		var loan = load(id,today).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		var installments = db.query("""
				select due_date,principal_amount,remaining from loan_installment_balances
				where user_id=? and loan_id=? order by due_date
				""", (rs, row) -> {
			var due = rs.getObject("due_date",LocalDate.class);
			var amount = rs.getBigDecimal("principal_amount");
			var remaining = rs.getBigDecimal("remaining");
			var status = remaining.signum() == 0 ? "PAID" : due.isBefore(today) ? "OVERDUE"
					: due.equals(today) ? "DUE_TODAY" : "UPCOMING";
			return new Installment(due,money(amount),money(amount.subtract(remaining)),money(remaining),status);
		}, user,id);
		var payments = db.query("""
				select id,repayment_date,principal_amount,interest_amount from loan_repayments
				where user_id=? and loan_id=? order by repayment_date,created_at,id
				""", (rs, row) -> {
			var principal = rs.getBigDecimal("principal_amount");
			var interest = rs.getBigDecimal("interest_amount");
			return new Payment(rs.getObject("id",UUID.class),rs.getObject("repayment_date",LocalDate.class),
					money(principal),money(interest),money(principal.add(interest)));
		}, user,id);
		return new Detail(loan,installments,payments);
	}

	public Summary summary() {
		var user = owner.requireId();
		var parties = db.query(POSITIONS + """
				select party_id,name,
				    coalesce(sum(outstanding) filter(where direction='LENT'),0) receivable,
				    coalesce(sum(outstanding) filter(where direction='BORROWED'),0) liability,
				    coalesce(sum(overdue) filter(where direction='LENT'),0) overdue_in,
				    coalesce(sum(overdue) filter(where direction='BORROWED'),0) overdue_out
				from positions group by party_id,name order by name,party_id
				""", (rs, row) -> new PartyBalance(rs.getObject("party_id",UUID.class),rs.getString("name"),
				money(rs.getBigDecimal("receivable")),money(rs.getBigDecimal("liability")),
				money(rs.getBigDecimal("overdue_in")),money(rs.getBigDecimal("overdue_out"))),
				owner.today(),user,user);
		var receivable = BigDecimal.ZERO;
		var liability = BigDecimal.ZERO;
		var overdueIn = BigDecimal.ZERO;
		var overdueOut = BigDecimal.ZERO;
		for (var party : parties) {
			receivable = receivable.add(new BigDecimal(party.receivable()));
			liability = liability.add(new BigDecimal(party.liability()));
			overdueIn = overdueIn.add(new BigDecimal(party.overdueReceivable()));
			overdueOut = overdueOut.add(new BigDecimal(party.overdueLiability()));
		}
		return new Summary("INR",money(receivable),money(liability),money(overdueIn),money(overdueOut),parties);
	}
}
