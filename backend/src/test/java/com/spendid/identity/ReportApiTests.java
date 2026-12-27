package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class ReportApiTests extends AuthenticatedApiTest {
	@Test
	void periodComparisonSeparatesCashAndSpending() throws Exception {
		var bank = create(alice,"accounts",randomUUID(),LoanApiTests.BANK);
		var cash = create(alice,"accounts",randomUUID(),LoanApiTests.BANK.replace("BANK","CASH").replace("Savings","Wallet"));
		create(alice,"transfers",randomUUID(),"""
				{"sourceAccountId":"%s","destinationAccountId":"%s","amount":"30","currency":"INR","effectiveDate":"2025-01-31"}
				""".formatted(bank,cash));
		var expense = create(alice,"transactions",randomUUID(),"""
				{"kind":"EXPENSE","accountId":"%s","amount":"20.50","currency":"INR","effectiveDate":"2025-01-31",
				"splits":[{"amount":"20.50"}]}
				""".formatted(cash));
		create(alice,"refunds",randomUUID(),"""
				{"expenseId":"%s","accountId":"%s","amount":"5","currency":"INR","effectiveDate":"2025-02-01",
				"splits":[{"amount":"5"}]}
				""".formatted(expense,cash));
		var path = "reports?date=2025-02-01&period=";
		for (var unit : new String[]{"MONTH","DAY"}) {
			var data = get(alice,path+unit);
			assertThat(data.at("/previous/flow/expenses").asString()).isEqualTo("20.50");
			assertThat(data.at("/selected/categories/0/amount").asString()).isEqualTo("-5.00");
			assertThat(data.at("/currentBalances/CASH").asString()).isEqualTo("1014.50");
			assertThat(data.at("/currentBalances/BANK").asString()).isEqualTo("970.00");
		}
		assertThat(get(alice,path+"YEAR").at("/selected/flow/netCashFlow").asString()).isEqualTo("-15.50");
		assertThat(get(bob,path+"MONTH").at("/currentBalances/BANK").asString()).isEqualTo("0.00");
	}
}
