package com.spendid.transactions;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.CategorySpending;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(propagation = Propagation.MANDATORY)
class JdbcCategorySpending implements CategorySpending {
	private final CurrentOwner owner;
	private final JdbcTemplate db;

	JdbcCategorySpending(CurrentOwner owner, JdbcTemplate db) {
		this.owner = owner;
		this.db = db;
	}

	@Override
	public void lockExpenseCategory(UUID category) {
		var eligible = db.queryForList("""
				select kind='EXPENSE' and is_active from categories where user_id=? and id=? for no key update
				""", Boolean.class, owner.requireId(), category);
		if (eligible.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		if (!eligible.getFirst()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an active expense category");
		}
	}

	@Override
	public Map<UUID, Spending> forMonth(YearMonth month) {
		var user = owner.requireId();
		Map<UUID, Spending> result = new HashMap<>();
		// Propagate direct spending up the category tree. Keep archived categories and both
		// sides of reversals so corrections restate the original month exactly once.
		db.query("""
				with recursive direct as (
				    select l.category_id, sum(l.debit_amount-l.credit_amount) net
				    from financial_transactions t
				    join journal_lines l on (l.user_id,l.journal_entry_id)=(t.user_id,t.id)
				    join ledger_accounts a on (a.user_id,a.id)=(l.user_id,l.ledger_account_id)
				    where t.user_id=? and t.effective_date>=? and t.effective_date<?
				      and a.kind='GENERAL_EXPENSE' and l.category_id is not null
				    group by l.category_id
				), rollup_lines(category_id,net) as (
				    select category_id,net from direct
				    union all
				    select c.parent_id,r.net from rollup_lines r
				    join categories c on c.user_id=? and c.id=r.category_id
				    where c.parent_id is not null
				)
				select c.id,c.name,coalesce(sum(r.net),0) net from categories c
				left join rollup_lines r on r.category_id=c.id
				where c.user_id=? and c.kind='EXPENSE' group by c.id
				""", rs -> {
			result.put(rs.getObject("id", UUID.class), new Spending(rs.getString("name"),rs.getBigDecimal("net")));
		}, user, month.atDay(1), month.plusMonths(1).atDay(1), user, user);
		return result;
	}
}
