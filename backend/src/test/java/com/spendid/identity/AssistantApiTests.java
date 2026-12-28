package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

class AssistantApiTests extends AuthenticatedApiTest {
	private static final ConcurrentLinkedQueue<String> calls = new ConcurrentLinkedQueue<>();
	private static HttpServer server;
	private static volatile String answer;

	@DynamicPropertySource
	static void configure(DynamicPropertyRegistry registry) throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			try (exchange) {
				calls.add(new String(exchange.getRequestBody().readAllBytes()));
				byte[] bytes = """
						{"choices":[{"finish_reason":"stop","message":{"content":"%s"}}]}
						""".formatted(answer).getBytes();
				exchange.sendResponseHeaders(200, bytes.length);
				exchange.getResponseBody().write(bytes);
			}
		});
		server.start();
		registry.add("SPENDID_AI_PROVIDER", () -> "OPENAI");
		registry.add("SPENDID_AI_URL", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/");
		registry.add("SPENDID_AI_KEY", () -> "fake-test-key");
	}

	@AfterAll
	static void stop() { server.stop(0); }

	@BeforeEach
	void reset() {
		calls.clear();
		answer = "1";
	}

	private JsonNode post(String path, Object body, int status) throws Exception {
		return call(alice, "assistant/" + path, "POST", randomUUID(), mapper.writeValueAsString(body), status);
	}

	private JsonNode sent() {
		var request = mapper.readTree(calls.remove());
		assertThat(request.path("store").asBoolean()).isFalse();
		return mapper.readTree(request.at("/messages/1/content").asString());
	}

	@Test
	void categoryRequiresCurrentPreviewAndRejectsUntrustedOutput() throws Exception {
		var food = """
				{"kind":"EXPENSE","name":"Food"}
				""";
		var id = create(alice, "categories", randomUUID(), food);
		create(bob, "categories", randomUUID(), food.replace("Food","Private"));
		create(alice, "categories", randomUUID(), food.replace("EXPENSE","INCOME").replace("Food","Salary"));
		var draft = Map.of("description","Lunch","kind","EXPENSE");
		var preview = post("category",draft,200).path("preview");
		assertThat(calls).isEmpty();
		post("category",Map.of("description","Edited","kind","EXPENSE","approved",preview),409);
		assertThat(calls).isEmpty();
		var approved = Map.of("description","Lunch","kind","EXPENSE","approved",preview);
		assertThat(post("category",approved,200).at("/suggestion/id").asString()).isEqualTo(id);
		assertThat(sent()).isEqualTo(mapper.readTree("""
				{"description":"Lunch","categories":["Food"]}
				"""));
		answer = "2";
		post("category",approved,502);
		answer = "1 buy this";
		post("category",approved,502);
		create(alice,"categories",randomUUID(),food.replace("Food","Rent"));
		post("category",approved,409);
		assertThat(calls).hasSize(2);
		assertThat(count("journal_entries")).isZero();
	}

	@Test
	void monthlyFiguresAreOwnerScopedAndOnlyTheServerWritesTheHighlight() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),LoanApiTests.BANK);
		var month = Map.of("month","2025-02");
		var unchanged = post("insights",month,200);
		assertThat(unchanged.path("message").asString()).contains("Nothing was sent");
		create(alice,"transactions",randomUUID(),"""
				{"kind":"EXPENSE","accountId":"%s","amount":"20.51","currency":"INR","effectiveDate":"2025-01-31",
				"description":"Private","splits":[{"amount":"20.51"}]}
				""".formatted(bank));
		var preview = post("insights",month,200).path("preview");
		post("insights",Map.of("month","2025-03","approved",preview),409);
		assertThat(call(bob,"assistant/insights","POST",randomUUID(),mapper.writeValueAsString(month),200)
				).isEqualTo(unchanged);
		assertThat(calls).isEmpty();
		assertThat(preview.at("/data/totalsINR").size()).isEqualTo(2);
		answer = "1";
		int before = count("journal_entries");
		var reply = post("insights",Map.of("month","2025-02","approved",preview),200);
		assertThat(reply.path("message").asString()).contains("fell by INR 20.51");
		assertThat(sent()).isEqualTo(preview.path("data"));
		assertThat(preview.toString()).doesNotContain(bank,"Private",alice.id().toString());
		assertThat(count("journal_entries")).isEqualTo(before);
	}
}
