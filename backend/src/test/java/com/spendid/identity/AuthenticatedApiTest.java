package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.spendid.PostgresTestConfiguration;
import org.junit.jupiter.api.BeforeEach;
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
abstract class AuthenticatedApiTest {
	@LocalServerPort int port;
	@Autowired TokenService tokens;
	@Autowired ObjectMapper mapper;
	@Autowired JdbcTemplate db;

	final HttpClient http = HttpClient.newHttpClient();
	Client alice;
	Client bob;

	record Client(UUID id, String cookies, String csrf) {}

	URI uri(String path) {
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

	JsonNode call(Client client, String path, String method, UUID key, String body, int expected) throws Exception {
		var request = HttpRequest.newBuilder(uri(path)).header("Cookie", client.cookies());
		if (!method.equals("GET")) {
			request.header("Idempotency-Key", key.toString()).header("X-XSRF-TOKEN", client.csrf())
					.header("Content-Type","application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
		}
		var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(expected);
		return mapper.readTree(response.body());
	}

	JsonNode get(Client client, String path) throws Exception {
		return call(client, path, "GET", randomUUID(), "", 200);
	}

	String create(Client user, String path, UUID key, String body) throws Exception {
		return call(user, path, "POST", key, body, 201).path("id").asString();
	}

	int count(String table) {
		return db.queryForObject("select count(*) from " + table + " where user_id=?", Integer.class, alice.id());
	}
}
