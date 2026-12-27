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

	private String stage(String rows) throws Exception {
		var bytes = ("Date,Memo,Out,In,BankId,Ref\n"+rows).getBytes(UTF_8);
		var mapping = MAP.replace("{","{\"sourceId\":\"BankId\",\"reference\":\"Ref\",");
		return "imports/"+upload(alice,randomUUID(),"bank.csv",bytes,mapping,201);
	}

	private String row(String batch, int index) throws Exception {
		return "imports/rows/"+get(alice,batch).at("/records/"+index+"/id").asString();
	}

	private String decision(String path, String action, String fields) throws Exception {
		return """
				{"action":"%s","reason":"Verified against receipt","version":"%s"%s}
				""".formatted(action,get(alice,path).path("version").asString(),fields);
	}

	private String reconciliation() {
		return "imports/reconciliation?accountId="+account+"&from=2025-02-01&to=2025-02-28";
	}

	@Test
	void overlapBlocksRepeatedBankIdAndAllowsLinkWithoutReposting() throws Exception {
		var first = row(stage("3/2/2025,Cafe,10,,a1,r1"),0);
		var second = row(stage("4/2/2025,Coffee,10,,a1,r1"),0);
		var before = count("journal_entries");
		var stale = decision(second,"EXPENSE",",\"reviewedMatches\":true");
		assertThat(get(alice,first).at("/evidence/statements/0/reasons").toString()).contains("SOURCE_ID","REFERENCE");
		call(alice,first,"POST",randomUUID(),decision(first,"EXPENSE",""),409);
		create(alice,first,randomUUID(),decision(first,"EXPENSE",",\"reviewedMatches\":true"));
		call(alice,second,"POST",randomUUID(),stale,409);
		call(alice,second,"POST",randomUUID(),decision(second,"EXPENSE",",\"reviewedMatches\":true"),409);
		var id = get(alice,second).at("/evidence/ledger/0/id").asString();
		create(alice,second,randomUUID(),decision(second,"LINK",",\"transactionId\":\""+id+"\""));
		assertThat(count("journal_entries")).isEqualTo(before+1);
		var report = get(alice,reconciliation());
		assertThat(report.path("statementNet").asString()).isEqualTo("-10.00");
		assertThat(report.path("difference").asString()).isEqualTo("0.00");
		assertThat(report.path("unresolvedRows").size()).isZero();
		assertThat(report.path("unmatchedLedger").size()).isZero();
	}

	@Test
	void editedRowPreservesEvidenceAndRequiresSeparateConfirmation() throws Exception {
		var batch = stage("31/2/2025,Bad,,20,b1,\n3/2/2025,Footer,,,,");
		var path = row(batch,0);
		call(bob,path,"GET",randomUUID(),"",404);
		call(bob,reconciliation(),"GET",randomUUID(),"",404);
		call(alice,path,"POST",randomUUID(),decision(path,"INCOME",""),409);
		var edit = decision(path,"EDIT","""
				,"correction":{"date":"2025-02-03","description":"Interest","direction":"CREDIT","amount":"20","currency":"INR","sourceId":"b1"}
				""");
		call(bob,path,"POST",randomUUID(),edit,404);
		call(alice,path,"POST",randomUUID(),edit.replace("2025-02-03","2025-02-31"),400);
		create(alice,path,randomUUID(),edit);
		assertThat(get(alice,path).at("/history/0/evidence/row/issues").toString()).contains("INVALID_DATE");
		assertThat(get(alice,batch).at("/records/0/raw/0/value").asString()).isEqualTo("31/2/2025");
		assertThat(get(alice,reconciliation()).path("difference").asString()).isEqualTo("20.00");
		call(alice,path,"POST",randomUUID(),decision(path,"EXPENSE",""),400);
		create(alice,path,randomUUID(),decision(path,"INCOME",""));
		var footer = row(batch,1);
		create(alice,footer,randomUUID(),decision(footer,"IGNORE",""));
		assertThat(get(alice,batch).at("/batch/status").asString()).isEqualTo("REVIEWED");
		assertThat(get(alice,path).path("history").size()).isEqualTo(2);
	}

	@Test
	void simultaneousConfirmationsAndRollbackLeaveExactlyOneJournal() throws Exception {
		var path = row(stage("3/2/2025,Salary,,100,b2,"),0);
		var body = decision(path,"INCOME","");
		var key = randomUUID();
		int before = count("journal_entries");
		db.execute("alter table statement_reviews add constraint fail_review check (false) not valid");
		try {
			call(alice,path,"POST",key,body,500);
			assertThat(count("journal_entries")).isEqualTo(before);
			assertThat(count("statement_identifiers")).isZero();
		} finally {
			db.execute("alter table statement_reviews drop constraint fail_review");
		}
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = pool.submit(() -> create(alice,path,key,body));
			assertThat(create(alice,path,key,body)).isEqualTo(first.get());
		}
		call(alice,path,"POST",randomUUID(),body,409);
		assertThat(count("journal_entries")).isEqualTo(before+1);
	}

	@Test
	void oppositeTransferSidesShareOneJournal() throws Exception {
		var source = account;
		var outgoing = row(stage("3/2/2025,Move,90,,abc,"),0);
		account = create(alice,"accounts",randomUUID(),LoanApiTests.BANK.replace("Savings","Other"));
		var incoming = row(stage("3/2/2025,Received,,90,abc,"),0);
		assertThat(get(alice,outgoing).toString()).contains("POSSIBLE_TRANSFER");
		int before = count("journal_entries");
		create(alice,outgoing,randomUUID(),decision(outgoing,"TRANSFER",",\"reviewedMatches\":true,\"otherAccountId\":\""+account+"\""));
		var id = get(alice,incoming).at("/evidence/ledger/0/id").asString();
		create(alice,incoming,randomUUID(),decision(incoming,"LINK",",\"transactionId\":\""+id+"\""));
		assertThat(count("journal_entries")).isEqualTo(before+1);
		assertThat(get(alice,reconciliation()).path("ledgerNet").asString()).isEqualTo("90.00");
		account = source;
		assertThat(get(alice,reconciliation()).path("ledgerNet").asString()).isEqualTo("-90.00");
	}

	@Test
	void manualMovementMustMatchAccountAmountAndDirection() throws Exception {
		var id = create(alice,"transactions",randomUUID(),"""
				{"kind":"EXPENSE","accountId":"%s","effectiveDate":"2025-02-01","currency":"INR",
				 "amount":"30","description":"Meal","splits":[{"amount":"30"}]}
				""".formatted(account));
		var batch = stage("3/2/2025,Lunch,30,,x,\n3/2/2025,Other,31,,y,\n3/2/2025,Incoming,,30,z,");
		var path = row(batch,0);
		var link = ",\"transactionId\":\""+id+"\"";
		assertThat(get(alice,path).at("/evidence/ledger/0/id").asString()).isEqualTo(id);
		assertThat(get(alice,reconciliation()).path("unmatchedLedger").size()).isOne();
		for (int index : new int[]{1,2}) {
			var wrong = row(batch,index);
			call(alice,wrong,"POST",randomUUID(),decision(wrong,"LINK",link),400);
		}
		int before = count("journal_entries");
		create(alice,path,randomUUID(),decision(path,"LINK",link));
		assertThat(count("journal_entries")).isEqualTo(before);
		assertThat(get(alice,reconciliation()).path("unresolvedRows").size()).isEqualTo(2);
		account = create(alice,"accounts",randomUUID(),LoanApiTests.BANK.replace("Savings","Other"));
		var other = row(stage("3/2/2025,Lunch,30,,x,"),0);
		call(alice,other,"POST",randomUUID(),decision(other,"LINK",link),404);
	}
}
