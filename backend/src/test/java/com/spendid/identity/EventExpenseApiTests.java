package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

class EventExpenseApiTests extends AuthenticatedApiTest {
	private static final String BANK = """
			{"name":"Savings","kind":"BANK","openedOn":"2025-01-01","currency":"INR","openingBalance":"5000"}
			""";
	private static final String REVERSE = """
			{"reason":"Wrong bill"}
			""";
	private String path;
	private String owner;
	private String sam;
	private String jo;
	private String lee;

	@BeforeEach
	void roster() throws Exception {
		var event = "events/" + create(alice,"events",randomUUID(),"""
				{"name":"Dinner","ownerName":"Alex"}
				""");
		path = event + "/expenses";
		owner = get(alice,event).at("/participants/0/id").asString();
		sam = create(alice,event+"/participants",randomUUID(),"{\"name\":\"Sam\"}");
		jo = create(alice,event+"/participants",randomUUID(),"{\"name\":\"Jo\"}");
		lee = create(alice,event+"/participants",randomUUID(),"{\"name\":\"Lee\"}");
	}

	private String bill(String payer, String account, String... people) {
		var shares = List.of(people).stream().map(id -> "{\"participantId\":\"" + id + "\"}").toList();
		return """
				{"payerId":"%s",%s"description":"Dinner","effectiveDate":"2025-02-01",
				 "split":{"amount":"3000","method":"EQUAL","currency":"INR","shares":[%s]}}
				""".formatted(payer, account.isEmpty() ? "" : "\"accountId\":\"" + account + "\",", String.join(",",shares));
	}

	@Test
	void ownerPaymentIsOneCashMovementWithOnlyPersonalShareExpensed() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var category = create(alice,"categories",randomUUID(),"{\"name\":\"Food\",\"kind\":\"EXPENSE\"}");
		var body = bill(owner,bank,owner,sam,jo,lee).replace("\"split\"", "\"categoryId\":\""+category+"\",\"split\"");
		var key = randomUUID();
		String id;
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(() -> create(alice,path,key,body));
			var retry = pool.submit(() -> create(alice,path,key,body));
			id = one.get(15,TimeUnit.SECONDS);
			assertThat(retry.get(15,TimeUnit.SECONDS)).isEqualTo(id);
		}
		call(alice,path,"POST",key,body.replace("3000","4000"),409);
		assertThat(count("event_expenses")).isEqualTo(1);
		assertThat(count("event_expense_allocations")).isEqualTo(4);
		assertThat(get(alice,path).at("/0/transactionId").asString()).isEqualTo(id);
		var entry = get(alice,"transactions/"+id);
		assertThat(entry.path("kind").asString()).isEqualTo("EVENT_EXPENSE");
		assertThat(entry.at("/lines/0/categoryId").asString()).isEqualTo(category);
		assertThat(entry.at("/lines/1/ledgerKind").asString()).isEqualTo("EVENT_RECEIVABLE");
		assertThat(entry.at("/lines/1/debit").asString()).isEqualTo("2250.00");
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("2000.00");
		var flows = get(alice,"cash-flow?accountId="+bank);
		assertThat(flows.path("outflow").asString()).isEqualTo("3000.00");
		assertThat(flows.path("expenses").asString()).isEqualTo("750.00");
		assertThat(flows.path("eventExpenseShare").asString()).isEqualTo("750.00");
		assertThat(flows.path("eventPayments").asString()).isEqualTo(flows.path("outflow").asString());
		call(alice,"transactions/"+id+"/corrections","POST",randomUUID(),
				"{\"action\":\"REVERSE\",\"reason\":\"Wrong bill\"}",409);
		var reverse = path+"/"+id+"/reversals";
		call(bob,reverse,"POST",randomUUID(),REVERSE,404);
		var reversal = create(alice,reverse,key,REVERSE);
		assertThat(create(alice,reverse,key,REVERSE)).isEqualTo(reversal);
		call(alice,reverse,"POST",randomUUID(),REVERSE,409);
		assertThat(get(alice,path).at("/0/reversedBy").asString()).isEqualTo(reversal);
		assertThat(get(alice,"transactions/"+id).path("reversedBy").asString()).isEqualTo(reversal);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("5000.00");
		assertThat(get(alice,"cash-flow").path("expenses").asString()).isEqualTo("0.00");
	}

	@Test
	void guestPaymentCreatesOnlyOwnersPayableEvenWithoutBankAccount() throws Exception {
		var id = create(alice,path,randomUUID(),bill(sam,"",owner,sam,jo,lee));
		var entry = get(alice,"transactions/"+id);
		assertThat(entry.path("amount").asString()).isEqualTo("750.00");
		assertThat(entry.at("/lines/1/ledgerKind").asString()).isEqualTo("EVENT_PAYABLE");
		assertThat(entry.at("/lines/1/credit").asString()).isEqualTo("750.00");
		var flows = get(alice,"cash-flow");
		assertThat(flows.path("outflow").asString()).isEqualTo("0.00");
		assertThat(flows.path("expenses").asString()).isEqualTo("750.00");
		assertThat(flows.path("eventExpenseShare").asString()).isEqualTo("750.00");
		assertThat(flows.path("eventPayments").asString()).isEqualTo(flows.path("outflow").asString());
		create(alice,path+"/"+id+"/reversals",randomUUID(),REVERSE);
		assertThat(get(alice,"cash-flow").path("expenses").asString()).isEqualTo("0.00");
	}

	@Test
	void guestOnlyExpenseAndReversalNeverTouchOwnerLedger() throws Exception {
		var id = create(alice,path,randomUUID(),bill(sam,"",jo,lee));
		assertThat(get(alice,path).at("/0/split/allocations/0/amount").asString()).isEqualTo("1500.00");
		assertThatThrownBy(() -> db.update("""
				insert into event_expense_allocations(user_id,event_id,expense_id,participant_id,allocated_amount)
				select user_id,event_id,id,?,1 from event_expenses where id=?
				""", UUID.fromString(owner),UUID.fromString(id))).isInstanceOf(DataIntegrityViolationException.class);
		create(alice,path+"/"+id+"/reversals",randomUUID(),REVERSE);
		assertThat(count("financial_transactions")).isZero();
		assertThat(count("ledger_accounts")).isZero();
		assertThat(count("event_expense_reversals")).isEqualTo(1);
	}

	@Test
	void invalidOrForeignInputsLeaveNoReceiptsOrCharges() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var other = create(bob,"accounts",randomUUID(),BANK);
		var key = randomUUID();
		var receipts = count("command_receipts");
		call(bob,path,"GET",key,"",404);
		call(bob,path,"POST",key,bill(owner,other,sam),404);
		call(alice,path,"POST",key,bill(owner,other,sam),404);
		for (var bad : List.of(bill(owner,"",sam),bill(jo,bank,owner),bill(owner,bank,sam,sam),
				bill(sam,"",jo).replace("2025","2999"),bill(randomUUID().toString(),"",jo))) {
			call(alice,path,"POST",key,bad,400);
		}
		assertThat(count("command_receipts")).isEqualTo(receipts);
		assertThat(count("event_expenses")).isZero();
		var id = create(alice,path,key,bill(owner,bank,sam));
		assertThat(get(alice,"transactions/"+id).at("/lines/0/debit").asString()).isEqualTo("3000.00");
		assertThat(get(alice,"cash-flow").path("expenses").asString()).isEqualTo("0.00");
	}

	@Test
	void allocationFailureRollsBackJournalAndRetryCanSucceed() throws Exception {
		var key = randomUUID();
		var before = count("command_receipts");
		var request = bill(sam,"",owner,sam);
		db.execute("""
				alter table event_expense_allocations add constraint simulate_failure
				check (allocated_amount <> 1500) not valid
				""");
		try {
			call(alice,path,"POST",key,request,500);
			assertThat(count("command_receipts")).isEqualTo(before);
			for (var table : List.of("event_expenses","event_expense_allocations","financial_transactions",
					"journal_entries","journal_lines","ledger_accounts")) {
				assertThat(count(table)).isZero();
			}
		} finally {
			db.execute("alter table event_expense_allocations drop constraint simulate_failure");
		}
		create(alice,path,key,request);
		assertThat(count("event_expenses")).isOne();
	}

	@Test
	void databaseRejectsUnbalancedAllocationsAndMissingOwnerJournal(
			@Autowired TransactionTemplate tx) {
		var event = UUID.fromString(path.split("/")[1]);
		for (var payer : List.of(sam,owner)) {
			var id = randomUUID();
			assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
				db.update("""
						insert into event_expenses(id,user_id,event_id,payer_id,effective_date,description,amount,method)
						values (?,?,?,?,date '2025-01-01','test',10,'CUSTOM')
						""", id, alice.id(), event, UUID.fromString(payer));
				db.update("""
						insert into event_expense_allocations(user_id,event_id,expense_id,participant_id,allocated_amount)
						values (?,?,?,?,?)
						""", alice.id(), event, id, UUID.fromString(jo), payer.equals(sam) ? 9 : 10);
			})).hasRootCauseInstanceOf(java.sql.SQLException.class)
					.hasStackTraceContaining("Invalid event allocations or owner link");
		}
		assertThat(count("event_expenses")).isZero();
	}

	@Test
	void balancesKeepOppositeDebtsSeparateAndExcludeReversedExpenses() throws Exception {
		var url = path.replace("/expenses","/balances");
		call(bob,url,"GET",randomUUID(),"",404);
		var empty = get(alice,url);
		assertThat(empty.path("debts").size()).isZero();
		assertThat(empty.path("participants").size()).isEqualTo(4);
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var first = create(alice,path,randomUUID(),bill(owner,bank,owner,sam).replace("3000","10.01"));
		create(alice,path,randomUUID(),bill(owner,bank,sam).replace("3000","2.01"));
		create(alice,path,randomUUID(),bill(sam,"",owner).replace("3000","3"));
		var before = count("financial_transactions");
		var balances = get(alice,url);
		assertThat(balances.path("totalExpenses").asString()).isEqualTo("15.02");
		var me = balances.at("/participants/0");
		assertThat(me.path("participantId").asString()).isEqualTo(owner);
		assertThat(me.path("paid").asString()).isEqualTo("12.02");
		assertThat(me.path("share").asString()).isEqualTo("8.01");
		assertThat(me.path("owedToParticipant").asString()).isEqualTo("7.01");
		assertThat(me.path("owedByParticipant").asString()).isEqualTo("3.00");
		assertThat(me.path("netBalance").asString()).isEqualTo("4.01");
		assertThat(balances.at("/participants/1/netBalance").asString()).isEqualTo("-4.01");
		assertThat(balances.at("/participants/2/netBalance").asString()).isEqualTo("0.00");
		assertThat(balances.path("debts").size()).isEqualTo(2);
		assertThat(balances.at("/debts/0/debtorId").asString()).isEqualTo(owner);
		assertThat(balances.at("/debts/0/creditorId").asString()).isEqualTo(sam);
		assertThat(balances.at("/debts/0/amount").asString()).isEqualTo("3.00");
		assertThat(balances.at("/debts/1/amount").asString()).isEqualTo("7.01");
		assertThat(count("financial_transactions")).isEqualTo(before);
		create(alice,path+"/"+first+"/reversals",randomUUID(),REVERSE);
		var updated = get(alice,url);
		assertThat(updated.path("totalExpenses").asString()).isEqualTo("5.01");
		assertThat(updated.at("/participants/0/netBalance").asString()).isEqualTo("-0.99");
		assertThat(updated.at("/debts/1/amount").asString()).isEqualTo("2.01");
	}

	@Test
	void thirdPartyBalancesStayWithinEventAndNeverCreatePersonalDebt() throws Exception {
		var other = create(alice,"events",randomUUID(),"{\"name\":\"Trip\",\"ownerName\":\"Alex\"}");
		create(alice,path,randomUUID(),bill(sam,"",sam,jo,lee));
		var balances = get(alice,path.replace("/expenses","/balances"));
		assertThat(balances.path("debts").size()).isEqualTo(2);
		assertThat(balances.at("/participants/0/netBalance").asString()).isEqualTo("0.00");
		assertThat(balances.at("/participants/1/netBalance").asString()).isEqualTo("2000.00");
		assertThat(balances.at("/participants/2/netBalance").asString()).isEqualTo("-1000.00");
		assertThat(balances.at("/debts/1/debtorId").asString()).isEqualTo(lee);
		assertThat(balances.at("/debts/1/creditorId").asString()).isEqualTo(sam);
		assertThat(get(alice,"events/"+other+"/balances").path("totalExpenses").asString()).isEqualTo("0.00");
		assertThat(count("financial_transactions")).isZero();
	}
}
