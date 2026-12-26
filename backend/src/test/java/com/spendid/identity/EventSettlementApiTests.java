package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class EventSettlementApiTests extends AuthenticatedApiTest {
	private static final String REVERSE = "{\"reason\":\"Wrong amount\"}";
	private static final String BANK = """
			{"name":"Bank","kind":"BANK","openedOn":"2025-01-01","currency":"INR","openingBalance":"1000"}
			""";
	private String event;
	private String payments;
	private String owner;
	private String sam;
	private String jo;
	private String bank;

	@BeforeEach
	void setupEvent() throws Exception {
		event = "events/" + create(alice,"events",randomUUID(),"{\"name\":\"Trip\",\"ownerName\":\"Alex\"}");
		payments = event + "/settlements";
		owner = get(alice,event).at("/participants/0/id").asString();
		sam = create(alice,event+"/participants",randomUUID(),"{\"name\":\"Sam\"}");
		jo = create(alice,event+"/participants",randomUUID(),"{\"name\":\"Jo\"}");
		bank = create(alice,"accounts",randomUUID(),BANK);
	}

	private String bill(String payer, String debtor, String amount) throws Exception {
		return create(alice,event+"/expenses",randomUUID(),"""
				{"payerId":"%s",%s"description":"Bill","effectiveDate":"2025-02-01",
				 "split":{"amount":"%s","method":"EQUAL","currency":"INR","shares":[{"participantId":"%s"}]}}
				""".formatted(payer,payer.equals(owner) ? "\"accountId\":\""+bank+"\"," : "",amount,debtor));
	}

	private String part(String expense, String amount) {
		return "{\"expenseId\":\""+expense+"\",\"amount\":\""+amount+"\"}";
	}

	private String payment(String payer, String payee, String amount, String... parts) {
		return """
				{"payerId":"%s","payeeId":"%s",%s"amount":"%s","currency":"INR",
				 "effectiveDate":"2025-02-02","allocations":[%s]}
				""".formatted(payer,payee,payer.equals(owner) || payee.equals(owner) ? "\"accountId\":\""+bank+"\"," : "",
						amount,String.join(",",parts));
	}

	@Test
	void collectionAcrossBillsRequiresExplicitReversalBeforeCorrection() throws Exception {
		var dinner = bill(owner,sam,"400");
		var taxi = bill(owner,sam,"200");
		var body = payment(sam,owner,"500",part(dinner,"300"),part(taxi,"200"));
		var key = randomUUID();
		var id = create(alice,payments,key,body);
		assertThat(create(alice,payments,key,body)).isEqualTo(id);
		call(alice,payments,"POST",key,body.replace("500","501"),409);
		assertThat(get(alice,payments).at("/0/allocations").size()).isEqualTo(2);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("900.00");
		var flow = get(alice,"cash-flow?accountId="+bank);
		assertThat(flow.path("eventCollections").asString()).isEqualTo("500.00");
		assertThat(flow.path("income").asString()).isEqualTo("0.00");
		assertThat(flow.path("netCashFlow").asString()).isEqualTo("-100.00");
		var balances = get(alice,event+"/balances");
		assertThat(balances.at("/participants/0/collections").asString()).isEqualTo("500.00");
		assertThat(balances.at("/participants/1/contributions").asString()).isEqualTo("500.00");
		assertThat(balances.at("/debts/0/amount").asString()).isEqualTo("100.00");
		var summary = get(alice,payments+"/summary");
		assertThat(summary.at("/totals/settled").asString()).isEqualTo("500.00");
		assertThat(summary.at("/totals/outstanding").asString()).isEqualTo("100.00");
		assertThat(summary.path("expenses").size()).isEqualTo(2);
		for (var item : summary.path("expenses")) {
			boolean isDinner = item.path("expenseId").asString().equals(dinner);
			assertThat(item.at("/totals/outstanding").asString()).isEqualTo(isDinner ? "100.00" : "0.00");
			assertThat(item.at("/totals/status").asString()).isEqualTo(isDinner ? "PARTIALLY_SETTLED" : "SETTLED");
		}
		var correction = event+"/expenses/"+dinner+"/reversals";
		call(alice,correction,"POST",key,REVERSE,409);
		call(alice,"transactions/"+id+"/corrections","POST",key,
				"{\"action\":\"REVERSE\",\"reason\":\"Wrong bill\"}",409);
		var reverse = payments+"/"+id+"/reversals";
		call(bob,reverse,"POST",key,REVERSE,404);
		var inverse = create(alice,reverse,key,REVERSE);
		assertThat(create(alice,reverse,key,REVERSE)).isEqualTo(inverse);
		call(alice,reverse,"POST",randomUUID(),REVERSE,409);
		assertThat(get(alice,"transactions/"+id).path("reversedBy").asString()).isEqualTo(inverse);
		assertThat(get(alice,payments).at("/0/reversedBy").asString()).isEqualTo(inverse);
		assertThat(get(alice,event+"/balances").at("/debts/0/amount").asString()).isEqualTo("600.00");
		assertThat(get(alice,payments+"/summary").at("/totals/status").asString()).isEqualTo("UNPAID");
		create(alice,correction,key,REVERSE);
		var corrected = get(alice,payments+"/summary");
		assertThat(corrected.path("expenses").size()).isOne();
		assertThat(corrected.at("/expenses/0/expenseId").asString()).isEqualTo(taxi);
		assertThat(corrected.at("/totals/outstanding").asString()).isEqualTo("200.00");
		assertThat(get(alice,event+"/balances").at("/debts/0/amount").asString()).isEqualTo("200.00");
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("800.00");
	}

	@Test
	void contributionsReducePayableWithoutExpensingCashTwice() throws Exception {
		var expense = bill(sam,owner,"50.01");
		create(alice,payments,randomUUID(),payment(owner,sam,"50",part(expense,"50")));
		call(alice,payments,"POST",randomUUID(),payment(owner,sam,"0.02",part(expense,"0.02")),409);
		create(alice,payments,randomUUID(),payment(owner,sam,"0.01",part(expense,"0.01")));
		assertThat(get(alice,event+"/balances").path("debts").size()).isZero();
		var flow = get(alice,"cash-flow");
		assertThat(flow.path("expenses").asString()).isEqualTo("50.01");
		assertThat(flow.path("eventContributions").asString()).isEqualTo("50.01");
		assertThat(flow.path("outflow").asString()).isEqualTo("50.01");
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("949.99");
	}

	@Test
	void competingGuestPaymentsCannotExceedBalanceOrReachLedger() throws Exception {
		var expense = bill(sam,jo,"100");
		var body = payment(jo,sam,"75",part(expense,"75"));
		int before = count("financial_transactions");
		java.util.concurrent.Callable<Integer> attempt = () -> {
			var request = HttpRequest.newBuilder(uri(payments)).header("Cookie",alice.cookies())
					.header("Idempotency-Key",randomUUID().toString()).header("X-XSRF-TOKEN",alice.csrf())
					.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
			return http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var a = pool.submit(attempt);
			var b = pool.submit(attempt);
			assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
		}
		assertThat(get(alice,event+"/balances").at("/debts/0/amount").asString()).isEqualTo("25.00");
		var id = get(alice,payments).at("/0/id").asString();
		create(alice,payments+"/"+id+"/reversals",randomUUID(),REVERSE);
		assertThat(count("financial_transactions")).isEqualTo(before);
		assertThat(get(alice,event+"/balances").at("/debts/0/amount").asString()).isEqualTo("100.00");
	}

	@Test
	void rejectsMisallocatedPaymentsAndRollsBackFailedPosting() throws Exception {
		var expense = bill(owner,sam,"10");
		var key = randomUUID();
		var body = payment(sam,owner,"10",part(expense,"10"));
		var before = count("command_receipts");
		call(bob,payments,"GET",key,"",404);
		call(bob,payments,"POST",key,body,404);
		call(alice,payments,"POST",key,body.replace(bank,create(bob,"accounts",randomUUID(),BANK)),404);
		for (var invalid : List.of(body.replace(sam,jo), body.replace("2025-02-02","2025-01-30"),
				body.replace("\"10\"","\"10.000\""), payment(sam,owner,"10",part(expense,"9")),
				payment(sam,owner,"10",part(expense,"5"),part(expense,"5")))) {
			call(alice,payments,"POST",key,invalid,400);
		}
		db.execute("alter table event_settlement_allocations add constraint simulate_failure check (amount<>10) not valid");
		try {
			call(alice,payments,"POST",key,body,500);
		} finally {
			db.execute("alter table event_settlement_allocations drop constraint simulate_failure");
		}
		assertThat(count("command_receipts")).isEqualTo(before);
		assertThat(count("event_settlements")).isZero();
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("990.00");
		create(alice,payments,key,body);
	}

	@Test
	void postgresRejectsOverpaymentAtCommit(@Autowired TransactionTemplate tx) throws Exception {
		var expense = bill(sam,jo,"10");
		var eventId = UUID.fromString(event.substring(7));
		var id = randomUUID();
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
			db.update("""
					insert into event_settlements(id,user_id,event_id,payer_id,payee_id,effective_date,amount)
					values (?,?,?,?,?,date '2025-02-02',11)
					""",id,alice.id(),eventId,UUID.fromString(jo),UUID.fromString(sam));
			db.update("""
					insert into event_settlement_allocations(user_id,event_id,settlement_id,expense_id,amount)
					values (?,?,?,?,11)
					""",alice.id(),eventId,id,UUID.fromString(expense));
		})).hasStackTraceContaining("Invalid payment allocation or overpayment");
		assertThat(count("event_settlements")).isZero();
	}

	@Test
	void summaryCountsEachBillOnceAndExcludesThePayersOwnShare() throws Exception {
		var path = payments+"/summary";
		call(bob,path,"GET",randomUUID(),"",404);
		assertThat(get(alice,path).at("/totals/status").asString()).isEqualTo("NO_OBLIGATIONS");
		var expense = create(alice,event+"/expenses",randomUUID(),"""
				{"payerId":"%s","accountId":"%s","description":"Lunch","effectiveDate":"2025-02-01",
				"split":{"method":"EQUAL","currency":"INR","amount":"10.00","shares":[
				{"participantId":"%s"},{"participantId":"%s"},{"participantId":"%s"}]}}
				""".formatted(owner,bank,owner,sam,jo));
		create(alice,payments,randomUUID(),payment(sam,owner,"3.32",part(expense,"3.32")));
		create(alice,payments,randomUUID(),payment(jo,owner,"3.33",part(expense,"3.33")));
		var before = count("financial_transactions");
		var summary = get(alice,path);
		assertThat(summary.path("totalExpenses").asString()).isEqualTo("10.00");
		assertThat(summary.at("/totals/owed").asString()).isEqualTo("6.66");
		assertThat(summary.at("/totals/settled").asString()).isEqualTo("6.65");
		assertThat(summary.at("/totals/outstanding").asString()).isEqualTo("0.01");
		assertThat(summary.at("/totals/status").asString()).isEqualTo("PARTIALLY_SETTLED");
		var shares = summary.at("/expenses/0/obligations");
		assertThat(shares.size()).isEqualTo(2);
		assertThat(shares.at("/0/debtorId").asString()).isEqualTo(sam);
		assertThat(shares.at("/0/totals/outstanding").asString()).isEqualTo("0.01");
		assertThat(shares.at("/1/totals/status").asString()).isEqualTo("SETTLED");
		assertThat(count("financial_transactions")).isEqualTo(before);
		create(alice,payments,randomUUID(),payment(sam,owner,"0.01",part(expense,"0.01")));
		assertThat(get(alice,path).at("/totals/status").asString()).isEqualTo("SETTLED");
	}

	@Test
	void equalOppositeDebtsDoNotSettleEachOther() throws Exception {
		bill(sam,jo,"20");
		bill(jo,sam,"20");
		bill(jo,jo,"5");
		var summary = get(alice,payments+"/summary");
		assertThat(summary.path("totalExpenses").asString()).isEqualTo("45.00");
		assertThat(summary.at("/totals/outstanding").asString()).isEqualTo("40.00");
		assertThat(summary.at("/totals/status").asString()).isEqualTo("UNPAID");
		assertThat(get(alice,event+"/balances").at("/participants/1/netBalance").asString()).isEqualTo("0.00");
	}
}
