package com.spendid.virtualfunds;

import static com.spendid.virtualfunds.Amounts.money;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.CategorySpending;
import com.spendid.virtualfunds.BudgetModels.*;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class BudgetService {
	private static final BigDecimal WARNING = new BigDecimal("0.80");
	private final JdbcTemplate db;
	private final CurrentOwner owner;
	private final CommandLog commands;
	private final CategorySpending categories;

	BudgetService(JdbcTemplate db, CurrentOwner owner, CommandLog commands, CategorySpending categories) {
		this.db = db;
		this.owner = owner;
		this.commands = commands;
		this.categories = categories;
	}

	private YearMonth month(String value) {
		if (!value.matches("[0-9]{4}-(0[1-9]|1[0-2])") || value.startsWith("0000")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use YYYY-MM");
		}
		return YearMonth.parse(value);
	}

	@Transactional
	public Result set(String month, UUID category, UUID key, SetLimit request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.SET_BUDGET, key, id, List.of(month, category, request), ignored -> {
			var limit = Amounts.positive(request.amount());
			var start = month(month).atDay(1);
			categories.lockExpenseCategory(category);
			db.update("""
					insert into category_budgets(id,user_id,category_id,month_start,limit_amount) values (?,?,?,?,?)
					""", id, user, category, start, limit);
		});
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Month list(@Nullable String requested) {
		var period = requested == null ? YearMonth.from(owner.today()) : month(requested);
		var spending = categories.forMonth(period);
		var budgets = db.query("""
				select distinct on (category_id) id,category_id,limit_amount from category_budgets
				where user_id=? and month_start=? order by category_id,revision desc
				""", (rs, row) -> {
			var category = rs.getObject("category_id", UUID.class);
			var usage = spending.get(category);
			var limit = rs.getBigDecimal("limit_amount");
			var spent = usage.net();
			var left = limit.subtract(spent);
			var alert = left.signum() <= 0 ? Alert.AT_100_PERCENT
					: spent.compareTo(limit.multiply(WARNING)) >= 0 ? Alert.AT_80_PERCENT : Alert.NONE;
			return new Budget(rs.getObject("id", UUID.class), category, usage.name(), money(limit), money(spent),
					money(left.max(BigDecimal.ZERO)), money(left.negate().max(BigDecimal.ZERO)), alert);
		}, owner.requireId(), period.atDay(1));
		return new Month(period.toString(), "INR", budgets);
	}
}
