package com.spendid.identity;

import static java.net.http.HttpRequest.BodyPublishers.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Executors;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ImportApiTests extends AuthenticatedApiTest {
	private static final String MAP = """
			{"date":"Date","description":"Memo","dateFormat":"DAY_FIRST","debit":"Out","credit":"In"}""";
	private static final byte[] CSV = ("\uFEFFDate,Memo,Out,In\r\n"
			+ "3/2/2025,\"Lunch,\nCafe\",12.3,\r\n3/2/2025,Refund,,12.30\r\n"
			+ "31/2/2025,Bad,0.001,\r\n3/2/2025,Both,10,10").getBytes(UTF_8);
	private String account;

	@BeforeEach
	void setupAccount() throws Exception {
		account = create(alice,"accounts",randomUUID(),LoanApiTests.BANK);
	}

	private String upload(Client user, UUID key, String name, byte[] file, String mapping, int status) throws Exception {
		var prefix = "--part\r\nContent-Disposition: form-data; name=\"mapping\"\r\nContent-Type: application/json\r\n\r\n"
				+ mapping + "\r\n--part\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
				+ "\"\r\nContent-Type: application/octet-stream\r\n\r\n";
		var request = HttpRequest.newBuilder(uri("imports?accountId=" + account))
				.header("Cookie",user.cookies()).header("X-XSRF-TOKEN",user.csrf())
				.header("Idempotency-Key",key.toString()).header("Content-Type","multipart/form-data; boundary=part")
				.POST(concat(ofString(prefix),ofByteArray(file),ofString("\r\n--part--\r\n"))).build();
		var response = http.send(request,HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return status == 201 ? mapper.readTree(response.body()).path("id").asString() : "";
	}

	@Test
	void reviewPreservesRawRecordsWithoutPosting() throws Exception {
		int journals = count("journal_entries");
		upload(bob,randomUUID(),"bank.csv",CSV,MAP,404);
		var id = upload(alice,randomUUID(),"bank.csv",CSV,MAP,201);
		call(bob,"imports/"+id,"GET",randomUUID(),"",404);
		assertThat(get(bob,"imports").size()).isZero();
		var page = get(alice,"imports/"+id+"?limit=2");
		assertThat(page.at("/batch/flaggedCount").asInt()).isEqualTo(2);
		assertThat(page.path("hasMore").asBoolean()).isTrue();
		assertThat(page.at("/records/0/raw/1/value").asString()).isEqualTo("Lunch,\nCafe");
		assertThat(page.at("/records/0/normalized/date").asString()).isEqualTo("2025-02-03");
		assertThat(page.at("/records/0/normalized/amount").asString()).isEqualTo("12.30");
		assertThat(page.at("/records/1/normalized/direction").asString()).isEqualTo("CREDIT");
		var tail = get(alice,"imports/"+id+"?offset=2");
		assertThat(tail.path("records").toString()).contains("INVALID_DATE","INVALID_AMOUNT","AMBIGUOUS_DIRECTION","PENDING_REVIEW");
		assertThat(count("journal_entries")).isEqualTo(journals);
	}

	@Test
	void retriesReopenOnlyTheSameAccountAndMapping() throws Exception {
		var key = randomUUID();
		try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = workers.submit(() -> upload(alice,key,"bank.csv",CSV,MAP,201));
			var id = upload(alice,randomUUID(),"copy.csv",CSV,MAP,201);
			assertThat(first.get()).isEqualTo(id);
			assertThat(upload(alice,key,"bank.csv",CSV,MAP,201)).isEqualTo(id);
			upload(alice,randomUUID(),"bank.csv",CSV,MAP.replace("DAY_FIRST","MONTH_FIRST"),409);
			assertThat(count("imported_records")).isEqualTo(4);
			account = create(alice,"accounts",randomUUID(),LoanApiTests.BANK.replace("Savings","Other"));
			upload(alice,key,"bank.csv",CSV,MAP,409);
			assertThat(upload(alice,randomUUID(),"bank.csv",CSV,MAP,201)).isNotEqualTo(id);
		}
	}

	@Test
	void excelRequiresSheetSelectionAndDoesNotEvaluateFormulas() throws Exception {
		var bytes = new ByteArrayOutputStream();
		try (var book = new XSSFWorkbook()) {
			book.createSheet("Other");
			var sheet = book.createSheet("Bank");
			var header = sheet.createRow(0);
			for (String name : new String[]{"Date","Memo","Out","In"}) {
				header.createCell(header.getPhysicalNumberOfCells()).setCellValue(name);
			}
			var row = sheet.createRow(1);
			row.createCell(0).setCellValue(LocalDate.of(2025,2,3));
			row.createCell(1).setCellValue("Food");
			row.createCell(2).getCTCell().setV("13.42");
			sheet.createRow(2).createCell(2).setCellFormula("1+2");
			book.write(bytes);
		}
		upload(alice,randomUUID(),"bank.xlsx",bytes.toByteArray(),MAP,400);
		var id = upload(alice,randomUUID(),"bank.xlsx",bytes.toByteArray(),MAP.replace("{","{\"sheet\":\"Bank\","),201);
		var page = get(alice,"imports/"+id);
		assertThat(page.at("/records/0/normalized/date").asString()).isEqualTo("2025-02-03");
		assertThat(page.at("/records/0/normalized/amount").asString()).isEqualTo("13.42");
		assertThat(page.at("/records/1/issues").toString()).contains("FORMULA_OR_CELL_ERROR");
		assertThat(page.at("/records/1/raw/2/value").asString()).isEqualTo("1+2");
	}

	@Test
	void malformedFilesAndAmbiguousMappingsLeaveNoBatch() throws Exception {
		upload(alice,randomUUID(),"bank.xlsx",CSV,MAP,400);
		upload(alice,randomUUID(),"bank.csv",CSV,MAP.replace("Out","In"),400);
		upload(alice,randomUUID(),"bank.csv",CSV,MAP.replace(",\"credit\":\"In\"",""),400);
		upload(alice,randomUUID(),"bank.csv",new byte[]{(byte)0xff},MAP,400);
		assertThat(count("import_batches")).isZero();
	}

	@Test
	void rowFailureRollsBackBatchAndRetryReceipt() throws Exception {
		var key = randomUUID();
		db.execute("alter table imported_records add constraint test_failure check (source_row<>3) not valid");
		try {
			upload(alice,key,"bank.csv",CSV,MAP,500);
			assertThat(count("import_batches")).isZero();
			assertThat(count("imported_records")).isZero();
		} finally {
			db.execute("alter table imported_records drop constraint test_failure");
		}
		upload(alice,key,"bank.csv",CSV,MAP,201);
		assertThat(count("imported_records")).isEqualTo(4);
	}
}
