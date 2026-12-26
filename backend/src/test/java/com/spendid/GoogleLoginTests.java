package com.spendid;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.spendid.identity.api.CurrentOwner;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = {"GOOGLE_CLIENT_ID=local-client", "GOOGLE_CLIENT_SECRET=test-only"})
@ActiveProfiles({"test", "google"})
@Import({PostgresTestConfiguration.class, GoogleLoginTests.OwnerProbe.class})
class GoogleLoginTests {

	// Exercise the same API a future account controller will use, only in this test context.
	@RestController
	record OwnerProbe(CurrentOwner owner, JdbcTemplate db) {
		@GetMapping("/api/test/ledger/{id}")
		List<String> find(@PathVariable UUID id) {
			return db.queryForList("select code from ledger_accounts where user_id=? and id=?",
					String.class, owner.requireId(), id);
		}
	}

	private static final ConcurrentHashMap<String, String> codes = new ConcurrentHashMap<>();
	private static final RSAKey key;
	private static final HttpServer provider;

	static {
		try {
			key = new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyID("local").generate();
			provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			provider.createContext("/keys", exchange ->
					json(exchange, "{\"keys\":[" + key.toPublicJWK().toJSONString() + "]}"));
			provider.createContext("/token", exchange -> {
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				String code = UriComponentsBuilder.newInstance().query(body).build().getQueryParams().getFirst("code");
				String token = codes.remove(code);
				json(exchange, """
						{"access_token":"local","token_type":"Bearer","expires_in":300,"id_token":"%s"}
						""".formatted(token));
			});
			provider.start();
		}
		catch (Exception ex) {
			throw new ExceptionInInitializerError(ex);
		}
	}

	private static void json(HttpExchange exchange, String body) throws IOException {
		try (exchange) {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			exchange.getResponseBody().write(bytes);
		}
	}

	@DynamicPropertySource
	static void localProvider(DynamicPropertyRegistry properties) {
		properties.add("SPENDID_JWT_KEY", () -> java.util.Base64.getEncoder().encodeToString(new byte[32]));
		String base = "http://127.0.0.1:" + provider.getAddress().getPort();
		String prefix = "spring.security.oauth2.client.provider.google.";
		properties.add(prefix + "token-uri", () -> base + "/token");
		properties.add(prefix + "jwk-set-uri", () -> base + "/keys");
		properties.add(prefix + "authorization-uri", () -> base + "/authorize");
	}

	@AfterAll
	static void stopProvider() {
		provider.stop(0);
	}

	@LocalServerPort int port;
	@Autowired JdbcTemplate db;
	@Autowired ObjectMapper mapper;

	private HttpClient browser() {
		return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private HttpResponse<String> get(HttpClient browser, String path) throws Exception {
		return browser.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
	}

	// Drive the real authorization redirect, callback, code exchange and signed ID token validation.
	private HttpResponse<String> login(HttpClient browser, String subject, String email,
			boolean verified, String audience) throws Exception {
		var start = get(browser, "/oauth2/authorization/google");
		assertThat(start.statusCode()).isEqualTo(302);
		var query = UriComponentsBuilder.fromUriString(start.headers().firstValue("location").orElseThrow())
				.build(true).getQueryParams();
		String code = UUID.randomUUID().toString();
		var claims = new JWTClaimsSet.Builder().issuer("https://accounts.google.com").subject(subject)
				.audience(audience).issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(300)))
				.claim("nonce", query.getFirst("nonce")).claim("email", email).claim("email_verified", verified)
				.build();
		var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("local").build(), claims);
		jwt.sign(new RSASSASigner(key));
		codes.put(code, jwt.serialize());
		return get(browser, "/login/oauth2/code/google?code=" + code + "&state=" + query.getFirst("state"));
	}

	private java.net.HttpCookie cookie(HttpClient browser, String name) {
		return ((CookieManager) browser.cookieHandler().orElseThrow()).getCookieStore().getCookies().stream()
				.filter(c -> c.getName().equals(name)).findFirst().orElseThrow();
	}

	private int post(HttpClient client, String path) throws Exception {
		var csrf = mapper.readTree(get(client, "/api/csrf").body());
		var request = HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.noBody())
				.header(csrf.path("csrfHeader").asString(), csrf.path("csrfToken").asString()).build();
		return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	private UUID sessionOwner(HttpClient client) throws Exception {
		var response = get(client, "/api/session?userId=" + UUID.randomUUID());
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).doesNotContain("access_token", "id_token", "@gmail.com", "subject");
		return UUID.fromString(mapper.readTree(response.body()).path("userId").asString());
	}

	@Test
	void separatesOwnersAndRevokesExistingSessions() throws Exception {
		var alice = browser();
		var bob = browser();
		var email = "shared@example.com";
		assertThat(login(alice, "alice", email, true, "local-client").statusCode()).isEqualTo(303);
		var first = sessionOwner(alice);
		assertThat(login(bob, "bob", email, true, "local-client").statusCode()).isEqualTo(303);
		var second = sessionOwner(bob);
		assertThat(second).isNotEqualTo(first);
		var ledger = UUID.randomUUID();
		db.update("insert into ledger_accounts(id,user_id,code,kind) values (?,?,'PRIVATE','BANK')", ledger, first);
		String path = "/api/test/ledger/" + ledger;
		assertThat(get(alice, path).body()).isEqualTo("[\"PRIVATE\"]");
		assertThat(get(bob, path + "?userId=" + first).body()).isEqualTo("[]");
		var again = browser();
		assertThat(login(again, "alice", "changed@gmail.com", true, "local-client").statusCode()).isEqualTo(303);
		assertThat(sessionOwner(again)).isEqualTo(first);
		db.update("update external_identities set disabled_at=now() where user_id=?", first);
		assertThat(get(alice, "/api/session").statusCode()).isEqualTo(401);
		assertThat(get(again, "/api/session").statusCode()).isEqualTo(401);
		assertThat(sessionOwner(bob)).isEqualTo(second);
	}

	@Test
	void concurrentFirstSignInsCreateOneOwner() throws Exception {
		try (var pool = Executors.newFixedThreadPool(2)) {
			var a = pool.submit(() -> login(browser(), "same", null, false, "local-client").statusCode());
			var b = pool.submit(() -> login(browser(), "same", null, false, "local-client").statusCode());
			assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactly(303, 303);
		}
		assertThat(db.queryForObject("select count(*) from external_identities where subject='same'",
				Integer.class)).isOne();
	}

	@Test
	void rejectsWrongGoogleAudienceBeforeProvisioning() throws Exception {
		assertThat(login(browser(), "wrong", "invalid@example.com", true, "another-client").statusCode()).isEqualTo(403);
		assertThat(db.queryForObject("select count(*) from external_identities where subject='wrong'",
				Integer.class)).isZero();
	}

	@Test
	void refreshWithoutAccessRotatesAndReplayRevokesOnlyThatGrant() throws Exception {
		var client = browser();
		var another = browser();
		login(client, "rotate", null, false, "local-client");
		login(another, "rotate", null, false, "local-client");
		var owner = sessionOwner(client);
		var access = cookie(client, "spendid_access");
		var refresh = cookie(client, "spendid_refresh");
		var old = refresh.getValue();
		assertThat(old.split("[.]").length).isEqualTo(3);
		assertThat(access.getValue().split("[.]").length).isEqualTo(3);
		access.setValue(old);
		assertThat(get(client, "/api/session").statusCode()).isEqualTo(401);
		var noCsrf = HttpRequest.newBuilder(uri("/api/refresh")).POST(HttpRequest.BodyPublishers.noBody()).build();
		assertThat(client.send(noCsrf, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
		assertThat(post(client, "/api/refresh")).isEqualTo(204);
		assertThat(sessionOwner(client)).isEqualTo(owner);
		assertThat(cookie(client, "spendid_refresh").getValue()).isNotEqualTo(old);

		var replay = browser();
		((CookieManager) replay.cookieHandler().orElseThrow()).getCookieStore().add(uri("/api"), refresh);
		assertThat(post(replay, "/api/refresh")).isEqualTo(401);
		assertThat(get(client, "/api/session").statusCode()).isEqualTo(401);
		assertThat(post(client, "/api/refresh")).isEqualTo(401);
		assertThat(sessionOwner(another)).isEqualTo(owner);
	}

	@Test
	void rejectsTamperingExpiredTokensAndSwappedPurposes() throws Exception {
		var client = browser();
		login(client, "claims", null, false, "local-client");
		var access = cookie(client, "spendid_access");
		var refresh = cookie(client, "spendid_refresh");
		var original = access.getValue();
		var jwt = SignedJWT.parse(original);
		var claims = jwt.getJWTClaimsSet();
		assertThat(claims.getExpirationTime().getTime() - claims.getIssueTime().getTime())
				.isBetween(599000L, 600000L);
		var expired = new SignedJWT(jwt.getHeader(), new JWTClaimsSet.Builder(claims)
				.issueTime(Date.from(Instant.now().minusSeconds(600)))
				.expirationTime(Date.from(Instant.now().minusSeconds(1))).build());
		expired.sign(new com.nimbusds.jose.crypto.MACSigner(new byte[32]));
		access.setValue(expired.serialize());
		assertThat(get(client, "/api/session").statusCode()).isEqualTo(401);
		access.setValue(original.substring(0, original.lastIndexOf('.') + 1) + "invalid");
		assertThat(get(client, "/api/session").statusCode()).isEqualTo(401);
		refresh.setValue(original);
		assertThat(post(client, "/api/refresh")).isEqualTo(401);
	}

	@Test
	void logoutRequiresCsrfAndInvalidatesTheSession() throws Exception {
		var client = browser();
		var login = login(client, "logout", "shared@example.com", true, "local-client");
		assertThat(login.statusCode()).isEqualTo(303);
		assertThat(login.headers().firstValue("location")).contains("/");
		assertThat(login.headers().allValues("set-cookie").toString()).contains("HttpOnly", "SameSite=Lax");
		var stolen = browser();
		var store = ((CookieManager) stolen.cookieHandler().orElseThrow()).getCookieStore();
		store.add(uri("/api"), (java.net.HttpCookie) cookie(client, "spendid_access").clone());
		store.add(uri("/api"), (java.net.HttpCookie) cookie(client, "spendid_refresh").clone());
		assertThat(sessionOwner(stolen)).isEqualTo(sessionOwner(client));
		var session = mapper.readTree(get(client, "/api/session").body());
		var logout = HttpRequest.newBuilder(uri("/api/logout")).POST(HttpRequest.BodyPublishers.noBody());
		assertThat(client.send(logout.build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
		logout.header(session.path("csrfHeader").asString(), session.path("csrfToken").asString());
		assertThat(client.send(logout.build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(204);
		assertThat(get(client, "/api/session").statusCode()).isEqualTo(401);
		assertThat(get(stolen, "/api/session").statusCode()).isEqualTo(401);
		assertThat(post(stolen, "/api/refresh")).isEqualTo(401);
	}
}
