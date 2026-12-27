package com.spendid.virtualfunds;

import static com.spendid.virtualfunds.Amounts.money;
import static com.spendid.virtualfunds.Amounts.positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.AccountLedger;
import com.spendid.virtualfunds.FundModels.*;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class FundService implements com.spendid.virtualfunds.api.FundSummary {
	@Override
	public String allocated() {
		return money(total(balances(owner.requireId())));
	}

	private final JdbcTemplate db;
	private final CurrentOwner owner;
	private final CommandLog commands;
	private final AccountLedger ledger;

	FundService(JdbcTemplate db, CurrentOwner owner, CommandLog commands, AccountLedger ledger) {
		this.db = db;
		this.owner = owner;
		this.commands = commands;
		this.ledger = ledger;
	}

	@Transactional
	public Result create(UUID key, Create request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.CREATE_FUND, key, id, request, ignored -> {
			var target = request.target();
			db.update("insert into virtual_funds(id,user_id,name,target_amount) values (?,?,?,?)",
					id, user, request.name().strip(), target == null || target.isNull() ? null : positive(target));
		});
	}

	private BigDecimal cash() {
		var total = BigDecimal.ZERO;
		for (var balance : ledger.balances().values()) {
			total = total.add(balance);
		}
		return total;
	}

	private record Balance(UUID id, String name, BigDecimal allocated, @Nullable BigDecimal target) {
		Fund view() {
			return new Fund(id, name, money(allocated), target == null ? null : money(target),
					target == null ? null : money(target.subtract(allocated).max(BigDecimal.ZERO)));
		}
	}

	private List<Balance> balances(UUID user) {
		return db.query("""
				select id,name,allocated,target_amount from fund_balances where user_id=? order by created_at,id
				""", (rs, row) -> new Balance(rs.getObject("id",UUID.class), rs.getString("name"),
				rs.getBigDecimal("allocated"),rs.getBigDecimal("target_amount")), user);
	}

	private BigDecimal total(List<Balance> funds) {
		var sum = BigDecimal.ZERO;
		for (var fund : funds) {
			sum = sum.add(fund.allocated());
		}
		return sum;
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Pool pool() {
		var funds = balances(owner.requireId());
		var cash = cash();
		var allocated = total(funds);
		var free = cash.subtract(allocated);
		return new Pool("INR", money(cash), money(allocated), money(free.max(BigDecimal.ZERO)),
				money(free.negate().max(BigDecimal.ZERO)), funds.stream().map(f -> f.view()).toList());
	}

	@Transactional(readOnly = true)
	public List<Movement> history() {
		return db.query("""
				select operation_id,fund_id,movement_type,amount,effective_date,created_at,notes
				from fund_allocation_movements where user_id=? order by created_at desc,operation_id,movement_type desc
				""", (rs, row) -> new Movement(rs.getObject("operation_id",UUID.class),rs.getObject("fund_id",UUID.class),
				rs.getString("movement_type"),"INR",money(rs.getBigDecimal("amount")),
				rs.getObject("effective_date",LocalDate.class),rs.getTimestamp("created_at").toInstant(),rs.getString("notes")),
				owner.requireId());
	}

	@Transactional
	public Result move(UUID key, Move request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.MOVE_FUNDS, key, id, request, ignored -> {
			var amount = positive(request.amount());
			var destination = request.destinationId();
			if ((request.action() == Action.REALLOCATE) != (destination != null)
					|| request.fundId().equals(destination)) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid destination");
			}
			// Re-read cash and allocations after any competing writer has committed.
			db.query("select lock_fund_pool(?)", rs -> {}, user);
			var funds = balances(user);
			var fund = funds.stream().filter(f -> f.id().equals(request.fundId())).findFirst()
					.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
			if (destination != null && funds.stream().noneMatch(f -> f.id().equals(destination))) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND);
			}
			if (request.action() == Action.ALLOCATE) {
				if (amount.compareTo(cash().subtract(total(funds))) > 0) {
					throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient unallocated cash");
				}
			} else if (amount.compareTo(fund.allocated()) > 0) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient fund balance");
			}
			var date = owner.today();
			if (destination == null) {
				leg(user, id, fund.id(), request.action().name(), amount, date, request.notes());
			} else {
				leg(user, id, fund.id(), "TRANSFER_OUT", amount, date, request.notes());
				leg(user, id, destination, "TRANSFER_IN", amount, date, request.notes());
			}
		});
	}

	private void leg(UUID user, UUID operation, UUID fund, String type, BigDecimal amount, LocalDate date,
			@Nullable String notes) {
		db.update("""
				insert into fund_allocation_movements(user_id,operation_id,fund_id,movement_type,amount,effective_date,notes)
				values (?,?,?,?,?,?,?)
				""", user, operation, fund, type, amount, date, notes);
	}
}
