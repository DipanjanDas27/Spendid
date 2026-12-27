package com.spendid;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(PostgresTestConfiguration.class)
class LedgerMigrationTests {

	@Autowired JdbcTemplate db;
	@Autowired TransactionTemplate tx;

	private final UUID owner = randomUUID();
	private final UUID bank = randomUUID();
	private final UUID cash = randomUUID();
	private final UUID equity = randomUUID();
	private final UUID expense = randomUUID();
	private final UUID income = randomUUID();
	private final UUID food = randomUUID();

	@BeforeEach
	void chart() {
		db.update("insert into users(id) values (?)", owner);
		account(owner, bank, "BANK");
		account(owner, cash, "CASH");
		account(owner, equity, "OPENING_EQUITY");
		account(owner, expense, "GENERAL_EXPENSE");
		account(owner, income, "GENERAL_INCOME");
		db.update("insert into categories(id,user_id,kind,name) values (?,?,'EXPENSE','Food')", food, owner);
	}

	private void account(UUID user, UUID ledger, String kind) {
		db.update("insert into ledger_accounts(id,user_id,code,kind) values (?,?,?,?)", ledger, user, kind, kind);
		if (kind.equals("BANK") || kind.equals("CASH")) {
			db.update("""
					insert into financial_accounts(id,user_id,ledger_account_id,kind,name,opened_on)
					values (?,?,?,?,?,date '2025-01-01')
					""", randomUUID(), user, ledger, kind, kind);
		}
	}

	private UUID header(String kind, UUID key, UUID reversal, UUID replaces) {
		UUID id = randomUUID();
		db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
					idempotency_key,request_fingerprint,opening_account_id,reversal_of,replaces)
				values (?,?,?,?,date '2025-01-01','example',?,decode(repeat('ab',32),'hex'),
					(select id from financial_accounts where ledger_account_id = ?),?,?)
				""", id, owner, owner, kind, key, kind.equals("OPENING") ? bank : null, reversal, replaces);
		return id;
	}

	private void line(UUID id, int number, UUID ledger, String debit, String credit, UUID category) {
		db.update("""
				insert into journal_lines(id,user_id,journal_entry_id,line_number,ledger_account_id,
					debit_amount,credit_amount,category_id) values (?,?,?,?,?,?::numeric,?::numeric,?)
				""", randomUUID(), owner, id, number, ledger, debit, credit, category);
	}

	private void journal(UUID id) {
		db.update("insert into journal_entries(id,user_id) values (?,?)", id, owner);
	}

	private void pair(UUID id, UUID debit, UUID credit, String amount) {
		journal(id);
		line(id, 1, debit, amount, "0", null);
		line(id, 2, credit, "0", amount, null);
	}

	private UUID post(String kind, UUID debit, UUID credit, String amount) {
		return tx.execute(status -> {
			var id = header(kind, randomUUID(), null, null);
			pair(id, debit, credit, amount);
			return id;
		});
	}

	// Assert database rejection, including failures raised only at commit.
	private static String sqlState(Throwable failure) {
		for (var cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql) {
				return sql.getSQLState();
			}
		}
		throw new AssertionError("Expected a database rejection", failure);
	}

	private void rejected(String state, Runnable action) {
		assertThat(sqlState(catchThrowable(() -> tx.executeWithoutResult(s -> action.run())))).isEqualTo(state);
	}

	@Test
	void migrationsAreRepeatable(@Autowired Flyway flyway) {
		flyway.validate();
		assertThat(flyway.migrate().migrationsExecuted).isZero();
	}

	@Test
	void postsSplitsAndDerivesBalances() {
		post("OPENING", bank, equity, "1000");
		post("TRANSFER", cash, bank, "200");
		tx.executeWithoutResult(s -> {
			var id = header("EXPENSE", randomUUID(), null, null);
			journal(id);
			line(id, 1, expense, "30.01", "0", food);
			line(id, 2, expense, "19.99", "0", null);
			line(id, 3, cash, "0", "50", null);
		});
		assertThat(balance(bank)).isEqualByComparingTo("800");
		assertThat(balance(cash)).isEqualByComparingTo("150");
		assertThat(balance(expense)).isEqualByComparingTo("50");
	}

	private java.math.BigDecimal balance(UUID account) {
		return db.queryForObject("select coalesce(sum(debit_amount-credit_amount),0) from journal_lines "
				+ "where user_id=? and ledger_account_id=?", java.math.BigDecimal.class, owner, account);
	}

	@ParameterizedTest
	@ValueSource(strings = {"-0.01", "0", "1.23001", "1.000", "NaN", "Infinity", "1000000000000000"})
	void rejectsInvalidOpeningWithoutLeavingRows(String amount) {
		rejected("23514", () -> post("OPENING", bank, equity, amount));
		assertThat(db.queryForObject("select count(*) from financial_transactions where user_id=?",
				Integer.class, owner)).isZero();
		post("OPENING", bank, equity, "0.01");
		rejected("23505", () -> post("OPENING", bank, equity, "1"));
	}

	@Test
	void rejectsIncompleteAndMisclassifiedEntries() {
		rejected("23514", () -> header("INCOME", randomUUID(), null, null));
		rejected("23514", () -> journal(header("INCOME", randomUUID(), null, null)));
		rejected("23514", () -> {
			var id = header("EXPENSE", randomUUID(), null, null);
			journal(id);
			line(id, 1, expense, "1", "0", food);
			line(id, 2, bank, "0", "2", null);
		});
		rejected("23514", () -> post("TRANSFER", bank, bank, "1"));
		rejected("23514", () -> post("TRANSFER", expense, bank, "1"));
		rejected("23514", () -> post("OPENING", cash, equity, "1"));
		rejected("23514", () -> {
			var id = header("INCOME", randomUUID(), null, null);
			journal(id);
			line(id, 1, bank, "1", "0", null);
			line(id, 2, income, "0", "1", food);
		});
	}

	@Test
	void isolatesOwnersEvenWithIdenticalLedgerCodes() {
		var other = randomUUID();
		var otherBank = randomUUID();
		db.update("insert into users(id) values (?)", other);
		account(other, otherBank, "BANK");
		rejected("23503", () -> post("TRANSFER", bank, otherBank, "1"));
		rejected("23505", () -> account(owner, randomUUID(), "BANK"));
	}

	@Test
	void forbidsChangingOrExtendingHistory() {
		var id = post("INCOME", bank, income, "5");
		rejected("23514", () -> line(id, 3, bank, "1", "0", null));
		rejected("23514", () -> db.update("delete from journal_lines where journal_entry_id=?", id));
		rejected("23514", () -> db.update("update financial_transactions set description='edit' where id=?", id));
		rejected("23514", () -> db.update("delete from journal_entries where id=?", id));
	}

	@Test
	void correctsAnOpeningOnceWithAnExactInverse() {
		var first = post("OPENING", bank, equity, "5");
		rejected("23514", () -> pair(header("REVERSAL", randomUUID(), first, null), equity, bank, "4"));
		rejected("23514", () -> pair(header("OPENING", randomUUID(), null, first), bank, equity, "6"));
		tx.executeWithoutResult(s -> {
			pair(header("REVERSAL", randomUUID(), first, null), equity, bank, "5");
			pair(header("OPENING", randomUUID(), null, first), bank, equity, "6");
		});
		rejected("23505", () -> pair(header("REVERSAL", randomUUID(), first, null), equity, bank, "5"));
		assertThat(balance(bank)).isEqualByComparingTo("6");
	}

	@Test
	void separateOwnersCanReuseKeysButCannotReverseEachOthersEntries() {
		var key = randomUUID();
		var first = tx.execute(s -> {
			var id = header("INCOME", key, null, null);
			pair(id, bank, income, "3");
			return id;
		});
		var other = randomUUID();
		var otherBank = randomUUID();
		var otherIncome = randomUUID();
		db.update("insert into users(id) values (?)", other);
		account(other, otherBank, "BANK");
		account(other, otherIncome, "GENERAL_INCOME");
		tx.executeWithoutResult(s -> {
			var id = randomUUID();
			db.update("""
					insert into financial_transactions(id,user_id,actor_id,kind,effective_date,
						description,idempotency_key,request_fingerprint)
					values (?,?,?,'INCOME',date '2025-01-01','other',?,decode(repeat('cd',32),'hex'))
					""", id, other, other, key);
			db.update("insert into journal_entries(id,user_id) values (?,?)", id, other);
			db.update("""
					insert into journal_lines(id,user_id,journal_entry_id,line_number,ledger_account_id,
						debit_amount,credit_amount) values (?,?,?,1,?,9,0),(?,?,?,2,?,0,9)
					""", randomUUID(), other, id, otherBank, randomUUID(), other, id, otherIncome);
		});
		assertThat(balance(bank)).isEqualByComparingTo("3");
		rejected("23503", () -> db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,
					description,idempotency_key,request_fingerprint,reversal_of)
				values (?,?,?,'REVERSAL',date '2025-01-01','invalid',?,decode(repeat('cd',32),'hex'),?)
				""", randomUUID(), other, other, randomUUID(), first));
	}

	@Test
	void zeroOpeningNeedsNoJournalAndCorrectingToZeroOnlyReverses() {
		assertThat(balance(bank)).isEqualByComparingTo("0");
		var first = post("OPENING", bank, equity, "1");
		tx.executeWithoutResult(s -> pair(header("REVERSAL", randomUUID(), first, null), equity, bank, "1"));
		assertThat(balance(bank)).isEqualByComparingTo("0");
		assertThat(db.queryForObject("select count(*) from journal_entries where user_id=?",
				Integer.class, owner)).isEqualTo(2);
	}

	@Test
	void rejectsCategoryCycles() {
		var a = randomUUID();
		var b = randomUUID();
		rejected("23503", () -> db.update("""
				insert into categories(id,user_id,kind,name,parent_id)
				values (?,?,'EXPENSE','A',?), (?,?,'EXPENSE','B',?)
				""", a, owner, b, b, owner, a));
	}

	@Test
	void rejectsInvalidSidesAndCurrency() {
		rejected("23514", () -> {
			var id = header("INCOME", randomUUID(), null, null);
			journal(id);
			line(id, 1, bank, "2", "1", null);
			line(id, 2, income, "0", "1", null);
		});
		rejected("23514", () -> db.update("""
				insert into ledger_accounts(id,user_id,code,kind,currency_code) values (?,?,'USD','BANK','USD')
				""", randomUUID(), owner));
	}

	@Test
	void reversalMustPreserveCategory() {
		var first = tx.execute(s -> {
			var id = header("EXPENSE", randomUUID(), null, null);
			journal(id);
			line(id, 1, expense, "2", "0", food);
			line(id, 2, bank, "0", "2", null);
			return id;
		});
		rejected("23514", () -> pair(header("REVERSAL", randomUUID(), first, null), bank, expense, "2"));
	}

	@Test
	void rejectedCommitReleasesKeyAndRollsBackOtherWrites() {
		var key = randomUUID();
		rejected("23514", () -> {
			db.update("update categories set is_active=false where id=?", food);
			header("INCOME", key, null, null);
		});
		assertThat(db.queryForObject("select is_active from categories where id=?", Boolean.class, food)).isTrue();
		tx.executeWithoutResult(s -> pair(header("INCOME", key, null, null), bank, income, "1"));
	}

	@Test
	void concurrentRetriesCommitOnlyOnce() throws Exception {
		var key = randomUUID();
		race(() -> pair(header("INCOME", key, null, null), bank, income, "10"));
		assertThat(balance(bank)).isEqualByComparingTo("10");
	}

	@Test
	void concurrentCorrectionsCannotReverseTwice() throws Exception {
		var first = post("INCOME", bank, income, "10");
		race(() -> pair(header("REVERSAL", randomUUID(), first, null), income, bank, "10"));
		assertThat(balance(bank)).isEqualByComparingTo("0");
	}

	private void race(Runnable operation) throws Exception {
		var barrier = new CyclicBarrier(2);
		Callable<String> attempt = () -> {
			var failure = catchThrowable(() -> tx.executeWithoutResult(s -> {
				try {
					barrier.await(10, TimeUnit.SECONDS);
				}
				catch (Exception ex) {
					throw new AssertionError(ex);
				}
				operation.run();
			}));
			return failure == null ? "committed" : sqlState(failure);
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var a = pool.submit(attempt);
			var b = pool.submit(attempt);
			assertThat(java.util.List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder("committed", "23505");
		}
	}

	private void refund(UUID original, String amount, UUID category) {
		var id = randomUUID();
		db.update("""
				insert into financial_transactions(id,user_id,actor_id,kind,effective_date,description,
					idempotency_key,request_fingerprint,refund_of)
				values (?,?,?,'REFUND',date '2025-01-02','refund',?,decode(repeat('ab',32),'hex'),?)
				""", id, owner, owner, randomUUID(), original);
		journal(id);
		line(id,1,bank,amount,"0",null);
		line(id,2,expense,"0",amount,category);
	}

	@Test
	void postgresEnforcesRefundSourceAndRemainingCategoryAmounts() {
		var original = post("EXPENSE",expense,bank,"10");
		var other = post("INCOME",bank,income,"10");
		rejected("23514", () -> refund(other,"1",null));
		rejected("23514", () -> refund(original,"1",food));
		tx.executeWithoutResult(status -> refund(original,"6",null));
		rejected("23514", () -> pair(header("REVERSAL",randomUUID(),original,null),bank,expense,"10"));
		rejected("23514", () -> refund(original,"4.01",null));
		tx.executeWithoutResult(status -> refund(original,"4",null));
	}

	@Test
	void rejectsLoanOverpaymentMisclassificationAndStandaloneReversal() {
		var receivable = randomUUID();
		var party = randomUUID();
		account(owner,receivable,"LOAN_RECEIVABLE");
		db.update("insert into loan_parties(id,user_id,name) values (?,?,'Sam')",party,owner);
		var loan = tx.execute(status -> {
			var id = header("LOAN_ORIGINATION",randomUUID(),null,null);
			pair(id,receivable,bank,"10");
			db.update("""
					insert into loans(id,user_id,party_id,direction,principal_amount,issue_date)
					values (?,?,?,'LENT',10,date '2025-01-01')
					""",id,owner,party);
			return id;
		});
		rejected("23514", () -> pair(header("REVERSAL",randomUUID(),loan,null),bank,receivable,"10"));
		for (var control : List.of(receivable,income)) {
			rejected("23514", () -> {
				var id = header("LOAN_REPAYMENT",randomUUID(),null,null);
				var amount = control.equals(receivable) ? "10.01" : "5";
				pair(id,bank,control,amount);
				db.update("""
						insert into loan_repayments(id,user_id,loan_id,principal_amount,interest_amount,repayment_date)
						values (?,?,?,?::numeric,0,date '2025-01-01')
						""",id,owner,loan,amount);
			});
		}
		assertThat(db.queryForObject("select outstanding from loan_totals where loan_id=?",Integer.class,loan))
				.isEqualTo(10);
	}
}
