package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.context.TestPropertySource;

@EnabledIfSystemProperty(named = "spendid.ollama", matches = "true")
@TestPropertySource(properties = {"SPENDID_AI_PROVIDER=OLLAMA", "SPENDID_OLLAMA_MODEL=qwen3:4b"})
class OllamaBrowserTests extends AuthenticatedApiTest {
	@Test
	void chooseCategorySaveOnceAndReviewMonthlyChange() throws Exception {
		create(alice, "accounts", randomUUID(), LoanApiTests.BANK);
		for (var name : new String[]{"Transport", "Groceries", "Rent"}) {
			create(alice, "categories", randomUUID(), """
					{"name":"%s","kind":"EXPENSE"}
					""".formatted(name));
		}
		int before = count("journal_entries");
		var process = new ProcessBuilder("node", "tests/ollama.mjs")
				.directory(new File("../frontend")).redirectErrorStream(true)
				.redirectOutput(new File("target/ollama-browser.log"));
		process.environment().put("SPENDID_TEST_SESSION", alice.cookies());
		process.environment().put("SPENDID_TEST_PORT", Integer.toString(port));
		assertEquals(0, process.start().waitFor(), "See target/ollama-browser.log");
		assertEquals(before + 1, count("journal_entries"));
	}
}
