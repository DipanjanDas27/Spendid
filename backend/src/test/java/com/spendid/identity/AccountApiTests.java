package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.spendid.PostgresTestConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"GOOGLE_CLIENT_ID=local-client", "GOOGLE_CLIENT_SECRET=test-only",
		"SPENDID_JWT_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@ActiveProfiles({"test","google"})
@Import(PostgresTestConfiguration.class)
class AccountApiTests {
	@LocalServerPort int port;
	@Autowired TokenService tokens;
	@Autowired ObjectMapper mapper;
	@Autowired JdbcTemplate db;

	private static final String BANK = """
			{"name":"Savings","kind":"BANK","openedOn":"2025-01-01","currency":"INR","openingBalance":"500.01"}
			""";
	private static final String CASH = BANK.replace("BANK","CASH").replace("500.01","0");
	private static final String CATEGORY = """
			{"name":"Travel","kind":"EXPENSE"}
			""";
	private static final String ARCHIVE = """
			{"name":"Archived","active":false}
			""";
	private final HttpClient http = HttpClient.newHttpClient();
	private Client alice;
	private Client bob;

	private record Client(UUID id, String cookies, String csrf) {}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + "/api/" + path);
	}

	private Client signIn() throws Exception {
		var subject = randomUUID().toString();
		var claims = Map.<String,Object>of("iss","https://accounts.google.com", "sub",subject);
		var login = tokens.login(new OidcIdToken("local", Instant.now(), Instant.now().plusSeconds(60), claims));
		var csrf = http.send(HttpRequest.newBuilder(uri("csrf")).build(), HttpResponse.BodyHandlers.ofString());
		var cookies = csrf.headers().firstValue("set-cookie").orElseThrow().split(";")[0]
				+ "; spendid_access=" + login.access();
		var id = db.queryForObject("select user_id from external_identities where subject=?", UUID.class, subject);
		return new Client(id, cookies, mapper.readTree(csrf.body()).path("csrfToken").asString());
	}

	@BeforeEach
	void owners() throws Exception {
		alice = signIn();
		bob = signIn();
	}

	private JsonNode call(Client client, String path, String method, UUID key, String body, int expected) throws Exception {
		var request = HttpRequest.newBuilder(uri(path)).header("Cookie", client.cookies());
		if (!method.equals("GET")) {
			request.header("Idempotency-Key", key.toString()).header("X-XSRF-TOKEN", client.csrf())
					.header("Content-Type","application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
		}
		var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(expected);
		return mapper.readTree(response.body());
	}

	private JsonNode get(Client client, String path) throws Exception {
		return call(client, path, "GET", randomUUID(), "", 200);
	}

	private String create(Client user, String path, UUID key, String body) throws Exception {
		return call(user, path, "POST", key, body, 201).path("id").asString();
	}

	private int count(String table) {
		return db.queryForObject("select count(*) from " + table + " where user_id=?", Integer.class, alice.id());
	}

	@Test
	void openingsAreAtomicBalancedAndCountedOnce() throws Exception {
		var key = randomUUID();
		var id = create(alice, "accounts", key, BANK);
		assertThat(create(alice, "accounts", key, BANK)).isEqualTo(id);
		call(alice, "accounts","POST", key, CASH, 409);
		create(alice, "accounts", randomUUID(), CASH);
		assertThat(count("ledger_accounts")).isEqualTo(5);
		assertThat(count("financial_transactions")).isOne();
		assertThat(count("journal_entries")).isOne();
		assertThat(count("journal_lines")).isEqualTo(2);
		assertThat(db.queryForObject("""
				select count(*) from journal_lines l join ledger_accounts a on a.id=l.ledger_account_id
				where l.user_id=? and ((a.kind='OPENING_EQUITY' and l.credit_amount=500.01)
					or (a.kind='BANK' and l.debit_amount=500.01))
				""", Integer.class, alice.id())).isEqualTo(2);
		var account = get(alice, "accounts/" + id);
		assertThat(account.path("balance").isString()).isTrue();
		assertThat(account.path("balance").asString()).isEqualTo("500.01");
		assertThat(account.path("currency").asString()).isEqualTo("INR");
		call(alice,"accounts/" + id,"PUT",randomUUID(),ARCHIVE,200);
		assertThat(get(alice,"accounts/" + id).path("active").asBoolean()).isFalse();
		assertThat(get(alice,"accounts").path("totalBalance").asString()).isEqualTo("500.01");
	}

	@Test
	void rejectsUnsafeInputsBeforeWriting() throws Exception {
		for (var value : List.of("-1", "1.000", "1.001", "NaN", "1e2", "1000000000000000")) {
			call(alice, "accounts", "POST", randomUUID(), BANK.replace("500.01", value), 400);
		}
		for (var body : List.of(BANK.replace("\"500.01\"", "123.45"), BANK.replace("INR","USD"),
				BANK.replace("2025", "2999"), BANK.replace("Savings","  "), BANK.replace("BANK","OTHER"),
				BANK.replace("\"BANK\"", "1"),
				BANK.replace("{","{\"userId\":\"" + bob.id() + "\","))) {
			call(alice, "accounts", "POST", randomUUID(), body, 400);
		}
		assertThat(count("ledger_accounts")).isZero();
		assertThat(count("command_receipts")).isZero();
	}

	@Test
	void separatesOwnerReadsWritesAndRetries() throws Exception {
		var key = randomUUID();
		var id = create(alice,"accounts",key,BANK);
		assertThat(create(bob,"accounts",key,CASH)).isNotEqualTo(id);
		call(bob,"accounts/" + id,"GET",key,"",404);
		call(bob,"accounts/" + id,"PUT",key,ARCHIVE,404);
		assertThat(get(bob,"accounts").path("totalBalance").asString()).isEqualTo("0.00");
		assertThat(get(alice,"accounts/" + id).path("active").asBoolean()).isTrue();
	}

	@Test
	void categoriesAndPayeesNeverPostCash() throws Exception {
		var parent = create(alice,"categories",randomUUID(),CATEGORY);
		var child = CATEGORY.replace("{", "{\"parentId\":\"" + parent + "\",");
		create(alice,"categories",randomUUID(),child);
		call(alice,"categories","POST",randomUUID(),child.replace("EXPENSE","INCOME"),400);
		call(bob,"categories","POST",randomUUID(),child,404);
		call(bob,"categories/" + parent,"PUT",randomUUID(),ARCHIVE,404);
		call(alice,"categories/" + parent,"PUT",randomUUID(),ARCHIVE,200);
		call(alice,"categories","POST",randomUUID(),child,400);
		var payee = create(alice,"payees",randomUUID(),"{\"name\":\"Shop\",\"type\":\"Merchant\"}");
		call(bob,"payees/" + payee,"PUT",randomUUID(),ARCHIVE,404);
		call(alice,"payees/" + payee,"PUT",randomUUID(),ARCHIVE,200);
		assertThat(get(alice,"payees").get(0).path("active").asBoolean()).isFalse();
		assertThat(get(alice,"categories").size()).isEqualTo(2);
		assertThat(get(bob,"categories").size()).isZero();
		assertThat(get(bob,"payees").size()).isZero();
		assertThat(count("ledger_accounts")).isZero();
		assertThat(count("journal_entries")).isZero();
	}

	@Test
	void failedPostingRollsBackAccountChartAndReceipt() throws Exception {
		var key = randomUUID();
		var request = BANK.replace("500.01", "1234.56");
		db.execute("alter table journal_lines add constraint simulate_failure check (debit_amount <> 1234.56) not valid");
		try {
			var result = http.send(HttpRequest.newBuilder(uri("accounts"))
					.header("Cookie", alice.cookies()).header("X-XSRF-TOKEN", alice.csrf())
					.header("Idempotency-Key", key.toString()).header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(request)).build(), HttpResponse.BodyHandlers.ofString());
			assertThat(result.statusCode()).isEqualTo(500);
			assertThat(result.body()).doesNotContain("simulate_failure", "1234.56", "journal_lines");
			for (String table : List.of("ledger_accounts", "financial_accounts", "command_receipts",
					"financial_transactions", "journal_entries", "journal_lines")) {
				assertThat(count(table)).isZero();
			}
		}
		finally {
			db.execute("alter table journal_lines drop constraint simulate_failure");
		}
		create(alice, "accounts", key, request);
		assertThat(count("financial_accounts")).isOne();
	}

	@Test
	void competingRetriesReturnOneResource() throws Exception {
		var key = randomUUID();
		try (var pool = Executors.newFixedThreadPool(2)) {
			var a = pool.submit(() -> create(alice,"accounts",key,BANK));
			var b = pool.submit(() -> create(alice,"accounts",key,BANK));
			assertThat(a.get(15,TimeUnit.SECONDS)).isEqualTo(b.get(15,TimeUnit.SECONDS));
		}
		assertThat(count("financial_accounts")).isOne();
		assertThat(count("financial_transactions")).isOne();
		assertThat(count("ledger_accounts")).isEqualTo(4);
	}

	private static final String PAYMENT = """
			{"kind":"EXPENSE","accountId":"%s","effectiveDate":"2025-01-01","currency":"INR",
			 "amount":"10.01","splits":[{"amount":"10","categoryId":"%s"},{"amount":"0.01"}],"payeeId":"%s"}
			""";

	@Test
	void concurrentPaymentAndIncomePostOnceWithExactSplits() throws Exception {
		var account = create(alice,"accounts",randomUUID(),CASH);
		var category = create(alice,"categories",randomUUID(),CATEGORY);
		var payee = create(alice,"payees",randomUUID(),"{\"name\":\"Shop\"}");
		var body = PAYMENT.formatted(account, category, payee);
		var key = randomUUID();
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(() -> create(alice,"transactions",key,body));
			var two = pool.submit(() -> create(alice,"transactions",key,body));
			var id = one.get(15, TimeUnit.SECONDS);
			assertThat(two.get(15, TimeUnit.SECONDS)).isEqualTo(id);
			assertThat(db.queryForObject("""
					select l.debit_amount from financial_transactions t join journal_lines l
					on t.id=l.journal_entry_id where t.id=? and t.payee_id=? and l.category_id=?
					""", String.class, UUID.fromString(id), UUID.fromString(payee), UUID.fromString(category))).isEqualTo("10");
		}
		assertThat(count("journal_lines")).isEqualTo(3);
		assertThat(get(alice,"accounts/"+account).path("balance").asString()).isEqualTo("-10.01");
		var income = body.replace("EXPENSE","INCOME").replace("\""+category+"\"","null");
		call(alice,"transactions","POST",key,income,409);
		create(alice,"transactions",randomUUID(),income);
		assertThat(get(alice,"accounts/"+account).path("balance").asString()).isEqualTo("0.00");
		assertThat(count("financial_transactions")).isEqualTo(2);
	}

	@Test
	void rejectedPaymentsRollBackReceiptsAndCannotCrossOwners() throws Exception {
		var account = create(alice,"accounts",randomUUID(),CASH);
		var category = create(alice,"categories",randomUUID(),CATEGORY);
		var payee = create(alice,"payees",randomUUID(),"{\"name\":\"Shop\"}");
		var body = PAYMENT.formatted(account, category, payee);
		var key = randomUUID();
		for (var invalid : List.of(body.replace("10.01","10.02"), body.replace("10.01","10.010"),
				body.replace("\"10.01\"","10.01"), body.replace("EXPENSE","INCOME"),
				body.replace("2025","2024"), body.replace("2025","2999"))) {
			call(alice,"transactions","POST",key,invalid,400);
		}
		call(bob,"transactions","POST",key,body,404);
		call(alice,"transactions","POST",key,body.replace(category,create(bob,"categories",randomUUID(),CATEGORY)),404);
		call(alice,"transactions","POST",key,body.replace(payee,create(bob,"payees",randomUUID(),"{\"name\":\"Other\"}")),404);
		assertThat(count("command_receipts")).isEqualTo(3);
		assertThat(count("financial_transactions")).isZero();
		create(alice,"transactions",key,body);
	}

	private static final String TRANSFER = """
			{"sourceAccountId":"%s","destinationAccountId":"%s","effectiveDate":"2025-01-01",
			 "currency":"INR","amount":"%s"}
			""";

	@Test
	void withdrawalAndRedepositKeepConsolidatedAssetsAndOnlyPostAssetLines() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var cash = create(alice,"accounts",randomUUID(),CASH);
		var key = randomUUID();
		var withdrawal = TRANSFER.formatted(bank,cash,"200.01");
		var deposit = TRANSFER.formatted(cash,bank,"50");
		try (var pool = Executors.newFixedThreadPool(3)) {
			var one = pool.submit(() -> create(alice,"transfers",key,withdrawal));
			var two = pool.submit(() -> create(alice,"transfers",key,withdrawal));
			var opposite = pool.submit(() -> create(alice,"transfers",randomUUID(),deposit));
			var id = one.get(15, TimeUnit.SECONDS);
			assertThat(two.get(15, TimeUnit.SECONDS)).isEqualTo(id);
			assertThat(opposite.get(15, TimeUnit.SECONDS)).isNotEqualTo(id);
		}
		call(alice,"transfers","POST",key,deposit,409);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("350.00");
		assertThat(get(alice,"accounts/"+cash).path("balance").asString()).isEqualTo("150.01");
		assertThat(get(alice,"accounts").path("totalBalance").asString()).isEqualTo("500.01");
		assertThat(count("financial_transactions")).isEqualTo(3); // includes one opening
		assertThat(count("journal_lines")).isEqualTo(6);
		assertThat(db.queryForObject("""
				select count(*) from financial_transactions t
				join journal_lines l on t.id=l.journal_entry_id
				join ledger_accounts a on a.id=l.ledger_account_id
				where t.user_id=? and t.kind='TRANSFER' and a.kind in ('BANK','CASH')
				and l.category_id is null and t.payee_id is null
				""", Integer.class, alice.id())).isEqualTo(4);
	}

	@Test
	void bothTransferAccountsMustBeOwnedActiveDistinctAndOpenOnTheDate() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var other = create(alice,"accounts",randomUUID(),BANK.replace("Savings","Other").replace("500.01","0"));
		var foreign = create(bob,"accounts",randomUUID(),CASH);
		var later = create(alice,"accounts",randomUUID(),CASH.replace("2025-01-01","2025-01-02"));
		var key = randomUUID();
		for (var body : List.of(TRANSFER.formatted(bank,foreign,"1"), TRANSFER.formatted(foreign,bank,"1"))) {
			call(alice,"transfers","POST",key,body,404);
		}
		for (var body : List.of(TRANSFER.formatted(bank,bank,"1"), TRANSFER.formatted(bank,later,"1"),
				TRANSFER.formatted(later,bank,"1"), TRANSFER.formatted(bank,other,"0"),
				TRANSFER.formatted(bank,other,"1.000"), TRANSFER.formatted(bank,other,"1").replace("2025","2999"))) {
			call(alice,"transfers","POST",key,body,400);
		}
		assertThat(count("command_receipts")).isEqualTo(3);
		assertThat(count("financial_transactions")).isEqualTo(1);
		var body = TRANSFER.formatted(bank,other,"1");
		var id = create(alice,"transfers",key,body);
		call(alice,"accounts/"+other,"PUT",randomUUID(),ARCHIVE,200);
		assertThat(create(alice,"transfers",key,body)).isEqualTo(id);
		call(alice,"transfers","POST",randomUUID(),body,400);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("499.01");
	}

	private static final String REVERSE = """
			{"action":"REVERSE","reason":"Duplicate entry"}
			""";

	private String corrections(String id) {
		return "transactions/" + id + "/corrections";
	}

	@Test
	void failedReplacementRollsBackThenCorrectsSplitExpenseExactlyOnce() throws Exception {
		var cash = create(alice,"accounts",randomUUID(),CASH);
		var category = create(alice,"categories",randomUUID(),CATEGORY);
		var payee = create(alice,"payees",randomUUID(),"{\"name\":\"Shop\"}");
		var payment = PAYMENT.formatted(cash, category, payee);
		var original = create(alice,"transactions",randomUUID(),payment);
		var path = corrections(original);
		var key = randomUUID();
		var body = """
				{"action":"REPLACE","reason":"Wrong amount and date","posting":%s}
				""".formatted(payment.replace("2025-01-01","2025-02-01").replace("10.01","20.01"));
		call(bob,path,"POST",key,REVERSE,404);
		call(alice,path,"POST",key,body,400);
		assertThat(count("financial_transactions")).isEqualTo(1);
		assertThat(count("command_receipts")).isEqualTo(4);
		assertThat(get(alice,"accounts/"+cash).path("balance").asString()).isEqualTo("-10.01");
		var corrected = body.replace("\"10\"","\"20\"");
		var replacement = create(alice,path,key,corrected);
		assertThat(create(alice,path,key,corrected)).isEqualTo(replacement);
		call(alice,path,"POST",key,REVERSE,409);
		call(alice,path,"POST",randomUUID(),REVERSE,409);
		assertThat(count("journal_lines")).isEqualTo(9);
		assertThat(get(alice,"accounts/"+cash).path("balance").asString()).isEqualTo("-20.01");
		var inverse = db.queryForObject("""
				select r.id from financial_transactions r join financial_transactions p on p.replaces=r.reversal_of
				where r.reversal_of=? and p.id=? and r.effective_date=date '2025-01-01'
				and p.effective_date=date '2025-02-01' and r.actor_id=? and r.payee_id=?
				""", UUID.class, UUID.fromString(original), UUID.fromString(replacement), alice.id(), UUID.fromString(payee));
		call(alice,corrections(inverse.toString()),"POST",randomUUID(),REVERSE,409);
		create(alice,corrections(replacement),randomUUID(),REVERSE);
		assertThat(get(alice,"accounts/"+cash).path("balance").asString()).isEqualTo("0.00");
	}

	@Test
	void competingTransferCorrectionsCommitOnePair() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var cash = create(alice,"accounts",randomUUID(),CASH);
		var path = corrections(create(alice,"transfers",randomUUID(),TRANSFER.formatted(bank,cash,"100")));
		var body = """
				{"action":"REPLACE","reason":"Wrong withdrawal","transfer":%s}
				""".formatted(TRANSFER.formatted(bank,cash,"25"));
		java.util.concurrent.Callable<Integer> attempt = () -> {
			var request = HttpRequest.newBuilder(uri(path)).header("Cookie",alice.cookies())
					.header("Idempotency-Key",randomUUID().toString()).header("X-XSRF-TOKEN",alice.csrf())
					.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
			return http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
		};
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(attempt);
			var two = pool.submit(attempt);
			assertThat(List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(201,409);
		}
		assertThat(count("financial_transactions")).isEqualTo(4);
		assertThat(get(alice,"accounts/"+cash).path("balance").asString()).isEqualTo("25.00");
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("475.01");
	}

	@Test
	void openingCorrectionPreservesAccountAndCanReverseToZero() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),BANK);
		var original = db.queryForObject("select id from financial_transactions where opening_account_id=?",
				UUID.class, UUID.fromString(bank));
		var path = corrections(original.toString());
		var body = """
				{"action":"REPLACE","reason":"Wrong opening","openingBalance":"99.99"}
				""";
		call(alice,path,"POST",randomUUID(),body.replace("REPLACE","REVERSE"),400);
		call(alice,path,"POST",randomUUID(),REVERSE.replace("REVERSE","REPLACE"),400);
		var replacement = create(alice,path,randomUUID(),body);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("99.99");
		var key = randomUUID();
		var id = create(alice,corrections(replacement),key,REVERSE);
		assertThat(create(alice,corrections(replacement),key,REVERSE)).isEqualTo(id);
		assertThat(count("financial_transactions")).isEqualTo(4);
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("0.00");
	}
}
