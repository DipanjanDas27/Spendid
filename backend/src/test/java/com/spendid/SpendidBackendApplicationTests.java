package com.spendid;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(PostgresTestConfiguration.class)
class SpendidBackendApplicationTests {

	@LocalServerPort
	private int port;

	@Test
	void connectsToIsolatedPostgres(@Autowired DataSource dataSource,
			@Autowired PostgreSQLContainer postgres) throws SQLException {
		var jdbc = new JdbcTemplate(dataSource);
		assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("spendid_test");
		assertThat(jdbc.queryForObject("show server_version_num", Integer.class)).isBetween(180000, 189999);
		try (var connection = dataSource.getConnection()) {
			assertThat(connection.getMetaData().getURL()).isEqualTo(postgres.getJdbcUrl());
		}
	}

	@Test
	void rollsBackDatabaseChanges(@Autowired TransactionTemplate transactions, @Autowired JdbcTemplate jdbc) {
		transactions.executeWithoutResult(status -> {
			jdbc.execute("create table rollback_probe (id integer primary key)");
			jdbc.update("insert into rollback_probe values (1)");
			assertThat(jdbc.queryForObject("select count(*) from rollback_probe", Integer.class)).isOne();
			status.setRollbackOnly();
		});
		assertThat(jdbc.queryForObject("select to_regclass('rollback_probe') is null", Boolean.class)).isTrue();
	}

	@Test
	void protectsApplicationAndHidesHealthDetails(@Autowired ObjectMapper mapper) throws Exception {
		var health = get("/actuator/health");
		assertThat(health.statusCode()).isEqualTo(200);
		var body = mapper.readTree(health.body());
		assertThat(body.path("status").asString()).isEqualTo("UP");
		assertThat(body.has("components")).isFalse();
		assertThat(body.has("details")).isFalse();
		assertThat(get("/api/private").statusCode()).isEqualTo(401);
	}

	private HttpResponse<String> get(String path) throws Exception {
		var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.header("Accept", "application/json").build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}
}
