package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class FundApiTests extends AuthenticatedApiTest {
	private static final String FUND = """
			{"name":"Reserve","currency":"INR","target":"500"}
			""";
	private static final String MOVES = "funds/movements";
	private String bank;
	private String reserve;
	private String travel;

	@BeforeEach
	void setup() throws Exception {
		bank = create(alice,"accounts",randomUUID(),LoanApiTests.BANK);
		create(alice,"accounts",randomUUID(),LoanApiTests.BANK.replace("BANK","CASH").replace("1000","100"));
		var key = randomUUID();
		reserve = create(alice,"funds",key,FUND);
		assertThat(create(alice,"funds",key,FUND)).isEqualTo(reserve);
		travel = create(alice,"funds",randomUUID(),"{\"name\":\"Trip\",\"currency\":\"INR\"}");
	}

	private String move(String action, String amount) {
		return """
				{"action":"%s","fundId":"%s","currency":"INR","amount":"%s"%s}
				""".formatted(action,reserve,amount,action.equals("REALLOCATE") ? ",\"destinationId\":\""+travel+"\"" : "");
	}

	@Test
	void allocationsArePairedAuditableAndIndependentOfCash() throws Exception {
		create(alice,MOVES,randomUUID(),move("ALLOCATE","1050.01"));
		var key = randomUUID();
		var body = move("REALLOCATE","100");
		var id = create(alice,MOVES,key,body);
		assertThat(create(alice,MOVES,key,body)).isEqualTo(id);
		call(alice,MOVES,"POST",key,move("REALLOCATE","101"),409);
		var history = get(alice,MOVES);
		assertThat(history.size()).isEqualTo(3);
		assertThat(history.at("/0/operationId").asString()).isEqualTo(id);
		assertThat(history.at("/1/operationId").asString()).isEqualTo(id);
		create(alice,MOVES,randomUUID(),move("RELEASE","50.01"));
		var pool = get(alice,"funds");
		assertThat(pool.path("cashBalance").asString()).isEqualTo("1100.00");
		assertThat(pool.path("unallocated").asString()).isEqualTo("100.00");
		assertThat(pool.at("/funds/0/allocated").asString()).isEqualTo("900.00");
		assertThat(pool.at("/funds/0/remainingToTarget").asString()).isEqualTo("0.00");
		assertThat(pool.at("/funds/1/allocated").asString()).isEqualTo("100.00");
		assertThat(count("financial_transactions")).isEqualTo(2);
		assertThat(count("journal_lines")).isEqualTo(4);
		assertThat(get(alice,"cash-flow").path("netCashFlow").asString()).isEqualTo("0.00");
	}

	@Test
	void realSpendingCreatesShortfallUntilRelease() throws Exception {
		create(alice,MOVES,randomUUID(),move("ALLOCATE","1100"));
		create(alice,"transactions",randomUUID(),"""
				{"kind":"EXPENSE","accountId":"%s","currency":"INR","effectiveDate":"2025-02-01",
				 "amount":"100","splits":[{"amount":"100"}]}
				""".formatted(bank));
		assertThat(get(alice,"funds").path("shortfall").asString()).isEqualTo("100.00");
		call(alice,MOVES,"POST",randomUUID(),move("ALLOCATE","0.01"),409);
		create(alice,MOVES,randomUUID(),move("REALLOCATE","10"));
		create(alice,MOVES,randomUUID(),move("RELEASE","100"));
		assertThat(get(alice,"funds").path("shortfall").asString()).isEqualTo("0.00");
		assertThat(get(alice,"funds").path("unallocated").asString()).isEqualTo("0.00");
	}

	@Test
	void ownerIsolationValidationAndFailedPairRollback() throws Exception {
		var foreign = create(bob,"funds",randomUUID(),FUND);
		assertThat(get(bob,"funds").path("funds").size()).isOne();
		call(bob,MOVES,"POST",randomUUID(),move("ALLOCATE","1"),404);
		call(alice,MOVES,"POST",randomUUID(),move("REALLOCATE","1").replace(travel,foreign),404);
		call(alice,MOVES,"POST",randomUUID(),move("RELEASE","1"),409);
		for (var invalid : List.of(move("ALLOCATE","1.000"),move("ALLOCATE","0"),
				move("REALLOCATE","2").replace(travel,reserve))) {
			call(alice,MOVES,"POST",randomUUID(),invalid,400);
		}
		create(alice,MOVES,randomUUID(),move("ALLOCATE","50"));
		var key = randomUUID();
		db.execute("alter table fund_allocation_movements add constraint simulate_failure check (movement_type<>'TRANSFER_IN') not valid");
		try {
			call(alice,MOVES,"POST",key,move("REALLOCATE","50"),500);
		} finally {
			db.execute("alter table fund_allocation_movements drop constraint simulate_failure");
		}
		assertThat(count("fund_allocation_movements")).isOne();
		create(alice,MOVES,key,move("REALLOCATE","50"));
		assertThat(get(bob,MOVES).size()).isZero();
	}

	@Test
	void concurrentAllocationsCannotSpendTheSamePool() throws Exception {
		Callable<Integer> attempt = () -> {
			var request = HttpRequest.newBuilder(uri(MOVES)).header("Cookie",alice.cookies())
					.header("Idempotency-Key",randomUUID().toString()).header("X-XSRF-TOKEN",alice.csrf())
					.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(move("ALLOCATE","600"))).build();
			return http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var a = pool.submit(attempt);
			var b = pool.submit(attempt);
			assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
		}
		assertThat(get(alice,"funds").path("unallocated").asString()).isEqualTo("500.00");
	}

	@Test
	void postgresRejectsUnpairedNegativeAndExcessMovements(@Autowired TransactionTemplate tx) {
		for (var type : List.of("ALLOCATE","RELEASE","TRANSFER_OUT")) {
			assertThatThrownBy(() -> tx.executeWithoutResult(status -> db.update("""
					insert into fund_allocation_movements(user_id,operation_id,fund_id,movement_type,amount,effective_date)
					select id,gen_random_uuid(),?,?,1101,(current_timestamp at time zone time_zone)::date
					from users where id=?
					""", UUID.fromString(reserve),type,alice.id()))).hasRootCauseInstanceOf(java.sql.SQLException.class);
		}
		assertThat(count("fund_allocation_movements")).isZero();
	}
}
