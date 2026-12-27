package com.spendid.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Opt in when frontend dependencies are installed. Uses the disposable test database and local test identity. */
@EnabledIfSystemProperty(named = "spendid.ui", matches = "true")
class LiveUiTests extends AuthenticatedApiTest {
	@Test
	void workspaceAgainstSpring() throws Exception {
		var process = new ProcessBuilder("npm", "test", "--", "src/Live.test.tsx")
				.directory(new File("../frontend")).redirectErrorStream(true)
				.redirectOutput(new File("target/workspace-test.log"));
		process.environment().put("SPENDID_TEST_SESSION", alice.cookies());
		process.environment().put("SPENDID_TEST_PORT", Integer.toString(port));
		assertEquals(0, process.start().waitFor());
	}
}
