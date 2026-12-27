package com.spendid.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.FileOutputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Opt in when frontend dependencies are installed. Uses the disposable test database and local test identity. */
@EnabledIfSystemProperty(named = "spendid.ui", matches = "true")
class LiveUiTests extends AuthenticatedApiTest {
	@Test
	void workspaceAgainstSpring() throws Exception {
		var process = new ProcessBuilder("npm", "test", "--", "src/tests/Live.test.tsx")
				.directory(new File("../frontend")).redirectErrorStream(true)
				.redirectOutput(new File("target/workspace-test.log"));
		process.environment().put("SPENDID_TEST_SESSION", alice.cookies());
		process.environment().put("SPENDID_TEST_PORT", Integer.toString(port));
		assertEquals(0, process.start().waitFor());
		if (Boolean.getBoolean("spendid.browser")) {
			try (var book = new XSSFWorkbook(); var output = new FileOutputStream("target/browser.xlsx")) {
				var sheet = book.createSheet("Statement");
				for (String[] cells : new String[][]{{"date","description","debit","credit"},
						{"2025-02-01","Excel purchase","9.00",""}}) {
					var row = sheet.createRow(sheet.getPhysicalNumberOfRows());
					for (String cell : cells) row.createCell(row.getPhysicalNumberOfCells()).setCellValue(cell);
				}
				book.write(output);
			}
			process.command("node", "tests/workspace.mjs").redirectOutput(new File("target/browser-test.log"));
			assertEquals(0, process.start().waitFor());
		}
	}
}
