package com.spendid.imports;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import com.spendid.accounts.api.StatementAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.imports.ImportModels.Normalized;
import com.spendid.imports.ReviewModels.*;
import com.spendid.transactions.api.StatementLedger;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Component
class StatementMatches {
	private final JdbcTemplate db;
	private final ObjectMapper mapper;
	private final CurrentOwner owner;
	private final StatementAccounts accounts;
	private final StatementLedger ledger;

	StatementMatches(JdbcTemplate db, ObjectMapper mapper, CurrentOwner owner, StatementAccounts accounts,
			StatementLedger ledger) {
		this.db = db;
		this.mapper = mapper;
		this.owner = owner;
		this.accounts = accounts;
		this.ledger = ledger;
	}

	private Item item(ResultSet rs, int index) throws SQLException {
		return new Item(rs.getObject("id",UUID.class),rs.getObject("account_id",UUID.class),
				rs.getObject("batch_id",UUID.class),rs.getInt("source_row"),
				mapper.readValue(rs.getString("normalized_data"),Normalized.class),mapper.readTree(rs.getString("issues")),
				rs.getString("processing_status"),rs.getObject("revision",UUID.class),rs.getObject("transaction_id",UUID.class));
	}

	Item find(UUID id) {
		return db.query("select * from statement_rows where user_id=? and id=?",this::item,owner.requireId(),id)
				.stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private static boolean equal(@Nullable String a, @Nullable String b) {
		return a!=null && !a.isBlank() && a.equals(b);
	}

	Evidence matches(Item row) {
		var data = row.data();
		var candidates = new ArrayList<Candidate>();
		var others = db.query("""
				select * from statement_rows where user_id=? and id<>? and processing_status<>'IGNORED'
				and ((account_id=? and (normalized_data->>'sourceId'=? or normalized_data->>'reference'=?))
				     or (normalized_data->>'amount'=? and (normalized_data->>'date')::date between ?::date-3 and ?::date+3))
				order by id
				""",this::item,owner.requireId(),row.id(),row.accountId(),data.sourceId(),data.reference(),
				data.amount(),data.date(),data.date());
		for (var other : others) {
			var reasons = new ArrayList<String>();
			var value = other.data();
			if (row.accountId().equals(other.accountId())) {
				if (equal(data.sourceId(),value.sourceId())) reasons.add("SOURCE_ID");
				if (equal(data.reference(),value.reference())) reasons.add("REFERENCE");
				if (equal(data.amount(),value.amount()) && data.direction()==value.direction()
						&& data.date()!=null && value.date()!=null
						&& Math.abs(data.date().toEpochDay()-value.date().toEpochDay())<=3) {
					reasons.add("AMOUNT_DIRECTION_NEAR_DATE");
				}
			} else if (data.direction()!=value.direction()) {
				reasons.add("POSSIBLE_TRANSFER");
			}
			if (!reasons.isEmpty()) candidates.add(new Candidate(other,reasons));
		}
		if (data.date()==null || data.amount()==null) return new Evidence(row,candidates,List.of());
		var movements = ledger.period(accounts.statementAsset(row.accountId()),data.date().minusDays(3),data.date().plusDays(3));
		return new Evidence(row,candidates,movements.stream()
				.filter(m -> row.signed().compareTo(new BigDecimal(m.signedAmount()))==0).toList());
	}

	Reconciliation reconcile(UUID account, LocalDate from, LocalDate to) {
		if (from.isAfter(to)) throw StatementReader.invalid("Invalid period");
		var movements = ledger.period(accounts.statementAsset(account),from,to);
		var active = new HashSet<UUID>();
		var ledgerTotal = BigDecimal.ZERO.setScale(2);
		for (var movement : movements) {
			active.add(movement.id());
			ledgerTotal = ledgerTotal.add(new BigDecimal(movement.signedAmount()));
		}
		var rows = db.query("""
				select * from statement_rows where user_id=? and account_id=? and processing_status<>'IGNORED'
				and (normalized_data->>'date' is null or (normalized_data->>'date')::date between ? and ?)
				order by batch_id,source_row
				""",this::item,owner.requireId(),account,from,to);
		var unresolved = new ArrayList<UUID>();
		var undated = new ArrayList<UUID>();
		var counted = new HashSet<UUID>();
		var total = BigDecimal.ZERO.setScale(2);
		for (var row : rows) {
			if (row.data().date()==null) {
				undated.add(row.id());
				continue;
			}
			var id = row.transactionId();
			if (id==null || !active.contains(id)) unresolved.add(row.id());
			if (row.issues().isEmpty() && (id==null || counted.add(id))) total = total.add(row.signed());
		}
		return new Reconciliation(total.toPlainString(),ledgerTotal.toPlainString(),total.subtract(ledgerTotal).toPlainString(),
				unresolved,undated,movements.stream().filter(m -> !counted.contains(m.id())).toList());
	}
}
