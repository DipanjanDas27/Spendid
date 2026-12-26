package com.spendid.accounts;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.TransactionQueries;
import com.spendid.transactions.api.TransactionQueries.*;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class TransactionReadController {
	private final TransactionQueries queries;
	private final CurrentOwner owner;
	private final JdbcTemplate db;

	TransactionReadController(TransactionQueries queries, CurrentOwner owner, JdbcTemplate db) {
		this.queries = queries;
		this.owner = owner;
		this.db = db;
	}

	@GetMapping("/transactions")
	History history(@RequestParam(required = false) @Nullable LocalDate from,
			@RequestParam(required = false) @Nullable LocalDate to,
			@RequestParam(required = false) @Nullable UUID accountId,
			@RequestParam(required = false) @Nullable Kind kind,
			@RequestParam(required = false) @Nullable UUID categoryId,
			@RequestParam(required = false) @Nullable UUID payeeId,
			@RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
		if (limit < 1 || limit > 100 || offset < 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page bounds");
		}
		var ids = accountIds();
		return queries.history(scope(from, to, accountId, ids), ids, null, kind, categoryId, payeeId, limit, offset);
	}

	@GetMapping("/transactions/{id}")
	Entry detail(@PathVariable UUID id) {
		return queries.history(new Scope(null, null, null), accountIds(), id, null, null, null, 1, 0)
				.items().stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@GetMapping("/cash-flow")
	CashFlow cashFlow(@RequestParam(required = false) @Nullable LocalDate from,
			@RequestParam(required = false) @Nullable LocalDate to,
			@RequestParam(required = false) @Nullable UUID accountId) {
		return queries.cashFlow(scope(from, to, accountId, accountIds()));
	}

	// Include archived accounts so their posted history remains accessible.
	private Map<UUID, UUID> accountIds() {
		Map<UUID, UUID> ids = new HashMap<>();
		db.query("select ledger_account_id,id from financial_accounts where user_id=?", rs -> {
			ids.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
		}, owner.requireId());
		return ids;
	}

	private Scope scope(@Nullable LocalDate from, @Nullable LocalDate to, @Nullable UUID account,
			Map<UUID, UUID> ids) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date range");
		}
		UUID asset = account == null ? null : ids.entrySet().stream().filter(e -> account.equals(e.getValue()))
				.map(entry -> entry.getKey()).findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		return new Scope(from, to, asset);
	}
}
