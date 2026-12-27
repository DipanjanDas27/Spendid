package com.spendid.accounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.spendid.accounts.AccountModels.Account;
import com.spendid.accounts.AccountModels.Create;
import com.spendid.accounts.AccountModels.Overview;
import com.spendid.accounts.AccountModels.Update;
import com.spendid.accounts.api.PostingAccounts;
import com.spendid.accounts.api.StatementAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.AccountLedger;
import com.spendid.transactions.api.Correction;
import com.spendid.transactions.api.ManualPosting;
import com.spendid.transactions.api.Refund;
import com.spendid.transactions.api.Transfer;
import com.spendid.transactions.api.PostingLedger;
import com.spendid.transactions.api.AccountLedger.Asset;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AccountService implements PostingAccounts, StatementAccounts {
	private static final Pattern INR = Pattern.compile("[0-9]{1,15}([.][0-9]{1,2})?");
	private final CurrentOwner owner;
	private final JdbcTemplate db;
	private final AccountLedger ledger;
	private final CommandLog commands;
	private final PostingLedger postings;

	AccountService(CurrentOwner owner, JdbcTemplate db, AccountLedger ledger, CommandLog commands, PostingLedger postings) {
		this.owner = owner;
		this.db = db;
		this.ledger = ledger;
		this.commands = commands;
		this.postings = postings;
	}

	@Transactional
	public Result post(UUID key, ManualPosting request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.POST_TRANSACTION, key, id, request, fingerprint -> {
			var asset = lockAsset(user, request.accountId(), request.effectiveDate());
			postings.post(id, asset, request, key, fingerprint, null);
		});
	}

	@Transactional
	public Result transfer(UUID key, Transfer request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.POST_TRANSACTION, key, id, request, fingerprint -> {
			postTransfer(user, id, request, key, fingerprint, null);
		});
	}

	@Transactional
	public Result refund(UUID key, Refund request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.POST_TRANSACTION, key, id, request, fingerprint ->
				postRefund(user, id, request, key, fingerprint, null));
	}

	private void postRefund(UUID user, UUID id, Refund request, UUID key, byte[] fingerprint, @Nullable UUID replaces) {
		postings.lockExpense(request.expenseId());
		var asset = lockAsset(user, request.accountId(), request.effectiveDate());
		postings.refund(id, asset, request, key, fingerprint, replaces);
	}

	@Transactional
	public Result correct(UUID original, UUID key, Correction request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.POST_TRANSACTION, key, id, List.of(original, request), fingerprint -> {
			if (!request.hasValidShape()) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "REPLACE requires exactly one replacement");
			}
			var inverse = request.action() == Correction.Action.REVERSE ? id : UUID.randomUUID();
			postings.reverse(original, inverse, id, request, key, fingerprint);
			if (request.refund() != null) {
				postRefund(user, id, request.refund(), key, fingerprint, original);
			}
			if (request.posting() != null) {
				var body = request.posting();
				var asset = lockAsset(user, body.accountId(), body.effectiveDate());
				postings.post(id, asset, body, key, fingerprint, original);
			}
			if (request.transfer() != null) {
				postTransfer(user, id, request.transfer(), key, fingerprint, original);
			}
		});
	}

	private void postTransfer(UUID user, UUID id, Transfer request, UUID key, byte[] fingerprint,
			@Nullable UUID replaces) {
		var source = request.sourceAccountId();
		var destination = request.destinationAccountId();
		if (source.equals(destination)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transfer accounts must differ");
		}
		// Opposite transfers must acquire both row locks in the same order.
		boolean sourceFirst = source.compareTo(destination) < 0;
		var first = lockAsset(user, sourceFirst ? source : destination, request.effectiveDate());
		var second = lockAsset(user, sourceFirst ? destination : source, request.effectiveDate());
		postings.transfer(id, sourceFirst ? first : second, sourceFirst ? second : first, request, key, fingerprint, replaces);
	}

	@Override
	@Transactional(readOnly = true)
	public UUID statementAsset(UUID account) {
		return db.queryForList("select ledger_account_id from financial_accounts where user_id=? and id=?",
				UUID.class, owner.requireId(), account).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@Override
	@Transactional(readOnly = true)
	public LocalDate openedOn(UUID account) {
		return db.queryForList("select opened_on from financial_accounts where user_id=? and id=?",
				LocalDate.class, owner.requireId(), account).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@Override
	@Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
	public UUID lockAsset(UUID account, LocalDate date) {
		return lockAsset(owner.requireId(), account, date);
	}

	private UUID lockAsset(UUID user, UUID account, LocalDate date) {
		var assets = db.query("""
				select ledger_account_id, opened_on, is_active from financial_accounts
				where user_id=? and id=? for update
				""", (rs, row) -> {
			if (!rs.getBoolean("is_active") || date.isBefore(rs.getObject("opened_on", LocalDate.class))
					|| date.isAfter(owner.today())) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Inactive account or invalid posting date");
			}
			return rs.getObject("ledger_account_id", UUID.class);
		}, user, account);
		return assets.stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@Transactional
	public Result create(UUID key, Create body) {
		var user = owner.requireId();
		if (!body.openingBalance().isString() || !INR.matcher(body.openingBalance().asString()).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a nonnegative INR decimal string with up to two paise digits");
		}
		var amount = new BigDecimal(body.openingBalance().asString()).setScale(2);
		var id = UUID.randomUUID();
		var payload = List.of(body.name().strip(), body.kind().name(), body.openedOn().toString(), amount.toPlainString());
		return commands.execute(Operation.CREATE_ACCOUNT, key, id, payload, fingerprint -> {
			if (body.openedOn().isAfter(owner.today()) || body.openedOn().getYear() < 1) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account opening date");
			}
			var asset = ledger.createAsset(body.kind());
			db.update("""
					insert into financial_accounts(id,user_id,ledger_account_id,kind,name,opened_on)
					values (?,?,?,?,?,?)
					""", id, user, asset, body.kind().name(), body.name().strip(), body.openedOn());
			if (amount.signum() > 0) {
				ledger.postOpening(id, asset, body.openedOn(), amount, key, fingerprint);
			}
		});
	}

	@Transactional
	public Result update(UUID id, UUID key, Update body) {
		var user = owner.requireId();
		return commands.execute(Operation.UPDATE_ACCOUNT, key, id, List.of(id, body), ignored -> {
			int changed = db.update("""
					update financial_accounts set name=?, is_active=?, updated_at=clock_timestamp()
					where user_id=? and id=?
					""", body.name().strip(), body.active(), user, id);
			if (changed == 0) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND);
			}
		});
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Overview list() {
		var accounts = load(null);
		var total = BigDecimal.ZERO;
		for (var account : accounts) {
			total = total.add(new BigDecimal(account.balance()));
		}
		return new Overview(accounts, "INR", total.setScale(2).toPlainString());
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Account get(UUID id) {
		return load(id).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private List<Account> load(@org.jspecify.annotations.Nullable UUID id) {
		var balances = ledger.balances();
		return db.query("""
				select id,name,kind,opened_on,is_active,currency_code,ledger_account_id
				from financial_accounts where user_id=? and (?::uuid is null or id=?)
				order by created_at,id
				""", (rs, row) -> {
			var balance = balances.getOrDefault(rs.getObject("ledger_account_id", UUID.class), BigDecimal.ZERO);
			return new Account(rs.getObject("id", UUID.class), rs.getString("name"), Asset.valueOf(rs.getString("kind")),
					rs.getObject("opened_on", LocalDate.class), rs.getBoolean("is_active"), rs.getString("currency_code"),
					balance.setScale(2).toPlainString(), balance.signum() < 0);
		}, owner.requireId(), id, id);
	}
}
