package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class LoanScheduleApiTests extends AuthenticatedApiTest {
	private static final String PLAN = """
			{"installments":[{"dueDate":"2099-06-01","principal":"60.01"},
			                 {"dueDate":"2025-05-01","principal":"40"}]}
			""";
	private String account;

	@BeforeEach
	void setup() throws Exception {
		account = create(alice,"accounts",randomUUID(),LoanApiTests.BANK);
	}

	private String loan(String direction, String extra) {
		return """
				{"accountId":"%s","direction":"%s","currency":"INR","issueDate":"2025-03-01",
				 "principal":"100.01","counterpartyName":"Sam"%s}
				""".formatted(account,direction,extra);
	}

	private void pay(String id, String principal, String interest) throws Exception {
		create(alice,"loans/"+id+"/repayments",randomUUID(),"""
				{"accountId":"%s","currency":"INR","repaymentDate":"2025-04-01","principal":"%s","interest":"%s"}
				""".formatted(account,principal,interest));
	}

	@Test
	void earlyPrincipalFillsOldestFirstAndInterestNeverChangesSchedule() throws Exception {
		var id = create(alice,"loans",randomUUID(),loan("LENT",",\"schedule\":"+PLAN));
		var path = "loans/"+id;
		pay(id,"10","5");
		var partial = get(alice,path);
		assertThat(partial.at("/loan/overduePrincipal").asString()).isEqualTo("30.00");
		assertThat(partial.at("/loan/status").asString()).isEqualTo("OVERDUE");
		assertThat(partial.at("/loan/dueDate").asString()).isEqualTo("2099-06-01");
		assertThat(partial.at("/installments/0/status").asString()).isEqualTo("OVERDUE");
		assertThat(get(alice,"loans/summary").path("overdueReceivable").asString()).isEqualTo("30.00");
		pay(id,"35","0");
		var early = get(alice,path);
		assertThat(early.at("/loan/status").asString()).isEqualTo("ACTIVE");
		assertThat(early.at("/loan/nextDueDate").asString()).isEqualTo("2099-06-01");
		assertThat(early.at("/installments/0/status").asString()).isEqualTo("PAID");
		assertThat(early.at("/installments/1/paid").asString()).isEqualTo("5.00");
		assertThat(early.at("/installments/1/remaining").asString()).isEqualTo("55.01");
		pay(id,"55.01","0");
		pay(id,"0","2");
		var finalState = get(alice,path);
		assertThat(finalState.at("/loan/status").asString()).isEqualTo("PRINCIPAL_REPAID");
		assertThat(finalState.at("/loan/outstandingPrincipal").asString()).isEqualTo("0.00");
		assertThat(finalState.at("/loan/interestPaid").asString()).isEqualTo("7.00");
		assertThat(finalState.at("/repayments").size()).isEqualTo(4);
		assertThat(finalState.at("/installments/1/status").asString()).isEqualTo("PAID");
	}

	@Test
	void oneDueDateCanBeAddedAfterPaymentWithoutReposting() throws Exception {
		var id = create(alice,"loans",randomUUID(),loan("BORROWED",""));
		pay(id,"25","2");
		var path = "loans/"+id+"/schedule";
		var key = randomUUID();
		var date = "{\"dueDate\":\"2025-09-01\"}";
		var before = count("financial_transactions");
		call(bob,path,"POST",key,date,404);
		assertThat(create(alice,path,key,date)).isEqualTo(id);
		assertThat(create(alice,path,key,date)).isEqualTo(id);
		call(alice,path,"POST",randomUUID(),PLAN,409);
		assertThat(count("financial_transactions")).isEqualTo(before);
		assertThat(get(alice,"loans/"+id).at("/installments/0/remaining").asString()).isEqualTo("75.01");
		assertThat(get(alice,"loans/summary").path("overdueLiability").asString()).isEqualTo("75.01");
	}

	@Test
	void samePartyCanOweAndBeOwedWithoutMergingNamesakes() throws Exception {
		var id = create(alice,"loans",randomUUID(),loan("LENT",""));
		var party = get(alice,"loans/"+id).at("/loan/partyId").asString();
		var reuse = loan("BORROWED","").replace("\"counterpartyName\":\"Sam\"","\"partyId\":\""+party+"\"");
		create(alice,"loans",randomUUID(),reuse);
		create(alice,"loans",randomUUID(),loan("LENT",""));
		pay(id,"10","5");
		var summary = get(alice,"loans/summary");
		assertThat(summary.path("parties").size()).isEqualTo(2);
		assertThat(summary.path("receivable").asString()).isEqualTo("190.02");
		assertThat(summary.path("liability").asString()).isEqualTo("100.01");
		for (var person : summary.path("parties")) {
			if (person.path("partyId").asString().equals(party)) {
				assertThat(person.path("receivable").asString()).isEqualTo("90.01");
				assertThat(person.path("liability").asString()).isEqualTo("100.01");
			}
		}
		assertThat(get(alice,"loans").size()).isEqualTo(3);
		assertThat(get(bob,"loans").size()).isZero();
		assertThat(get(bob,"loans/summary").path("receivable").asString()).isEqualTo("0.00");
		call(bob,"loans/"+id,"GET",randomUUID(),"",404);
		call(bob,"loans","POST",randomUUID(),reuse.replace(account,create(bob,"accounts",randomUUID(),LoanApiTests.BANK)),404);
	}

	@Test
	void invalidSchedulesRollBackOriginationAndDatabaseEnforcesTotal(@Autowired TransactionTemplate tx) throws Exception {
		var key = randomUUID();
		for (var plan : List.of(PLAN.replace("40","39.99"), PLAN.replace("40","40.000"),
				PLAN.replace("2099-06-01","2025-05-01"), PLAN.replace("2025-05","2025-02"),
				"{\"installments\":[]}", "{\"dueDate\":\"2024-01-01\"}")) {
			call(alice,"loans","POST",key,loan("LENT",",\"schedule\":"+plan),400);
		}
		assertThat(count("loans")).isZero();
		assertThat(count("financial_transactions")).isOne();
		var id = create(alice,"loans",key,loan("LENT",""));
		assertThatThrownBy(() -> tx.executeWithoutResult(status -> db.update("""
				insert into loan_installments(user_id,loan_id,due_date,principal_amount)
				values (?,?,date '2026-01-01',100)
				""",alice.id(),UUID.fromString(id)))).hasStackTraceContaining("Invalid principal schedule");
		assertThat(count("loan_installments")).isZero();
	}
}
