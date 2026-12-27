package com.spendid.transactions;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.StatementLedger;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(propagation = Propagation.MANDATORY)
class JdbcStatementLedger implements StatementLedger {
	private final CurrentOwner owner;
	private final JdbcTemplate db;

	JdbcStatementLedger(CurrentOwner owner, JdbcTemplate db) {
		this.owner = owner;
		this.db = db;
	}

	private static final String ACTIVE = """
			select t.id,t.effective_date,t.kind,t.description,l.debit_amount-l.credit_amount as amount
			from financial_transactions t join journal_lines l on (l.user_id,l.journal_entry_id)=(t.user_id,t.id)
			where t.user_id=? and l.ledger_account_id=? and t.kind not in ('OPENING','REVERSAL')
			and not exists(select from financial_transactions r where r.user_id=t.user_id and r.reversal_of=t.id)
			""";

	private Movement movement(ResultSet rs, int row) throws SQLException {
		return new Movement(rs.getObject(1,UUID.class),rs.getObject(2,LocalDate.class),rs.getString(3),
				rs.getString(4),rs.getBigDecimal(5).setScale(2).toPlainString());
	}

	@Override
	public List<Movement> period(UUID asset, LocalDate from, LocalDate to) {
		return db.query(ACTIVE + " and t.effective_date between ? and ? order by t.effective_date,t.id",
				this::movement,owner.requireId(),asset,from,to);
	}

	@Override
	public Movement lockMovement(UUID asset, UUID id) {
		var user = owner.requireId();
		// Check reversal state in a fresh snapshot after waiting for any concurrent correction.
		db.query("select id from financial_transactions where user_id=? and id=? for update", rs -> {}, user,id);
		return db.query(ACTIVE + " and t.id=?",this::movement,user,asset,id).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
