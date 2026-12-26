package com.spendid.transactions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.AccountLedger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
class JdbcAccountLedger implements AccountLedger {
	private final JdbcTemplate db;
	private final CurrentOwner owner;

	JdbcAccountLedger(JdbcTemplate db, CurrentOwner owner) {
		this.db = db;
		this.owner = owner;
	}

	@Override
	public UUID createAsset(Asset kind) {
		UUID user = owner.requireId();
		db.update("""
				insert into ledger_accounts(id, user_id, code, kind)
				select gen_random_uuid(), ?, kind, kind
				from (values ('GENERAL_INCOME'), ('GENERAL_EXPENSE'), ('OPENING_EQUITY')) as system(kind)
				on conflict (user_id, kind) where kind in ('GENERAL_INCOME','GENERAL_EXPENSE','OPENING_EQUITY')
				do nothing
				""", user);
		var asset = UUID.randomUUID();
		db.update("insert into ledger_accounts(id,user_id,code,kind) values (?,?,?,?)",
				asset, user, asset.toString(), kind.name());
		return asset;
	}

	@Override
	public void postOpening(UUID account, UUID asset, LocalDate date, BigDecimal amount, UUID key, byte[] fingerprint) {
		if (amount.signum() <= 0 || amount.scale() > 2 || amount.precision() - amount.scale() > 15) {
			throw new IllegalArgumentException("Invalid opening amount");
		}
		var user = owner.requireId();
		var entry = UUID.randomUUID();
		var equity = db.queryForObject("select id from ledger_accounts where user_id=? and kind='OPENING_EQUITY'",
				UUID.class, user);
		db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
					idempotency_key,request_fingerprint,opening_account_id)
				values (?,?,?,'OPENING',?,'Opening balance',?,?,?)
				""", entry, user, user, date, key, fingerprint, account);
		db.update("insert into journal_entries(id,user_id) values (?,?)", entry, user);
		// Both sides are constructed from the same positive, exact amount.
		db.update("""
				insert into journal_lines(id,user_id,journal_entry_id,line_number,ledger_account_id,
					debit_amount,credit_amount) values
					(gen_random_uuid(),?,?,1,?,?,0),
					(gen_random_uuid(),?,?,2,?,0,?)
				""", user, entry, asset, amount, user, entry, equity, amount);
	}

	@Override
	public Map<UUID, BigDecimal> balances() {
		Map<UUID, BigDecimal> result = new HashMap<>();
		db.query("""
				select l.ledger_account_id, sum(l.debit_amount-l.credit_amount) as balance
				from journal_lines l join ledger_accounts a on (a.user_id,a.id)=(l.user_id,l.ledger_account_id)
				where l.user_id=? and a.kind in ('BANK','CASH') group by l.ledger_account_id
				""", rs -> { result.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2)); }, owner.requireId());
		return result;
	}
}
