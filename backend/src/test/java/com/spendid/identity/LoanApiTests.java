package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoanApiTests extends AuthenticatedApiTest {
	static final String BANK = """
			{"name":"Savings","kind":"BANK","openedOn":"2025-01-01","currency":"INR","openingBalance":"1000"}
			""";
	private String bank;

	@BeforeEach
	void account() throws Exception {
		bank = create(alice,"accounts",randomUUID(),BANK);
	}

	private String loan(String direction) {
		return """
				{"direction":"%s","counterpartyName":"Sam","principal":"100.01","currency":"INR",
				 "issueDate":"2025-02-01","accountId":"%s"}
				""".formatted(direction,bank);
	}

	private String payment(String principal, String interest) {
		return """
				{"principal":"%s","interest":"%s","currency":"INR","repaymentDate":"2025-03-01","accountId":"%s"}
				""".formatted(principal,interest,bank);
	}

	@Test
	void lentPrincipalReturnsOnceAndOnlyInterestIsIncome() throws Exception {
		var key = randomUUID();
		var id = create(alice,"loans",key,loan("LENT"));
		assertThat(create(alice,"loans",key,loan("LENT"))).isEqualTo(id);
		call(alice,"loans","POST",key,loan("BORROWED"),409);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("899.99");
		var path = "loans/"+id+"/repayments";
		var partial = payment("40","2.50");
		var receipt = create(alice,path,key,partial);
		assertThat(create(alice,path,key,partial)).isEqualTo(receipt);
		call(alice,path,"POST",key,payment("41","2.50"),409);
		var journal = get(alice,"transactions/"+receipt);
		assertThat(journal.path("lines").size()).isEqualTo(3);
		assertThat(journal.path("amount").asString()).isEqualTo("42.50");
		assertThat(journal.at("/lines/1/ledgerKind").asString()).isEqualTo("LOAN_RECEIVABLE");
		call(alice,path,"POST",randomUUID(),payment("60.02","0"),409);
		create(alice,path,randomUUID(),payment("60.01","0"));
		assertThat(count("loan_repayments")).isEqualTo(2);
		var flow = get(alice,"cash-flow?accountId="+bank);
		assertThat(flow.path("outflow").asString()).isEqualTo("100.01");
		assertThat(flow.path("inflow").asString()).isEqualTo("102.51");
		assertThat(flow.path("income").asString()).isEqualTo("2.50");
		assertThat(flow.path("expenses").asString()).isEqualTo("0.00");
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("1002.50");
	}

	@Test
	void borrowingAndInterestPaymentKeepPrincipalSeparate() throws Exception {
		var id = create(alice,"loans",randomUUID(),loan("BORROWED"));
		var path = "loans/"+id+"/repayments";
		create(alice,path,randomUUID(),payment("0","1.25"));
		create(alice,path,randomUUID(),payment("100.01","3.00"));
		var flow = get(alice,"cash-flow");
		assertThat(flow.path("income").asString()).isEqualTo("0.00");
		assertThat(flow.path("expenses").asString()).isEqualTo("4.25");
		assertThat(flow.path("interestPaid").asString()).isEqualTo("4.25");
		assertThat(flow.path("netCashFlow").asString()).isEqualTo("-4.25");
		assertThat(flow.path("loanPrincipalIn").asString()).isEqualTo("100.01");
		assertThat(flow.path("loanPrincipalOut").asString()).isEqualTo("100.01");
	}

	@Test
	void rejectsInvalidAmountsDatesAndForeignAccounts() throws Exception {
		var foreign = create(bob,"accounts",randomUUID(),BANK);
		var body = loan("LENT");
		call(alice,"loans","POST",randomUUID(),body.replace(bank,foreign),404);
		call(alice,"loans","POST",randomUUID(),body.replace("100.01","0"),400);
		assertThat(count("loan_parties")).isZero();
		var id = create(alice,"loans",randomUUID(),body);
		var path = "loans/"+id+"/repayments";
		call(bob,path,"POST",randomUUID(),payment("1","0"),404);
		call(alice,path,"POST",randomUUID(),payment("1","0").replace(bank,foreign),404);
		for (var bad : List.of(payment("1","0").replace("2025-03","2025-01"),
				payment("1","0").replace("2025","2999"), payment("0","0"), payment("-1","0"),
				payment("0","1.230"),payment("1","999999999999999.99"),payment("1","0").replace("\"1\"","1"))) {
			call(alice,path,"POST",randomUUID(),bad,400);
		}
		assertThat(count("loan_repayments")).isZero();
		assertThat(count("command_receipts")).isEqualTo(2);
	}

	@Test
	void concurrentPrincipalPaymentsCannotOverpay() throws Exception {
		var path = "loans/"+create(alice,"loans",randomUUID(),loan("BORROWED"))+"/repayments";
		Callable<Integer> attempt = () -> {
			var request = HttpRequest.newBuilder(uri(path)).header("Cookie",alice.cookies())
					.header("Idempotency-Key",randomUUID().toString()).header("X-XSRF-TOKEN",alice.csrf())
					.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(payment("70","1"))).build();
			return http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var a = pool.submit(attempt);
			var b = pool.submit(attempt);
			assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
		}
		assertThat(count("loan_repayments")).isOne();
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("1029.01");
	}

	@Test
	void interestAfterPayoffAndBlockedCorrections() throws Exception {
		var id = create(alice,"loans",randomUUID(),loan("LENT"));
		var path = "loans/"+id+"/repayments";
		var paid = create(alice,path,randomUUID(),payment("100.01","0"));
		create(alice,path,randomUUID(),payment("0","0.01"));
		call(alice,path,"POST",randomUUID(),payment("0.01","0"),409);
		for (var target : List.of(id,paid)) {
			call(alice,"transactions/"+target+"/corrections","POST",randomUUID(),
					"{\"action\":\"REVERSE\",\"reason\":\"Wrong amount\"}",409);
		}
		assertThat(get(alice,"cash-flow").path("income").asString()).isEqualTo("0.01");
	}

	@Test
	void repaymentFailureLeavesNoPartialLedgerOrReceipt() throws Exception {
		var path = "loans/"+create(alice,"loans",randomUUID(),loan("LENT"))+"/repayments";
		var key = randomUUID();
		db.execute("alter table loan_repayments add constraint simulate_failure check (interest_amount<>1.23) not valid");
		try {
			call(alice,path,"POST",key,payment("10","1.23"),500);
			assertThat(count("financial_transactions")).isEqualTo(2);
			assertThat(count("command_receipts")).isEqualTo(2);
			assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("899.99");
		} finally {
			db.execute("alter table loan_repayments drop constraint simulate_failure");
		}
		create(alice,path,key,payment("10","1.23"));
	}
}
