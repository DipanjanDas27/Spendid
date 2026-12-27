package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;

class BudgetApiTests extends AuthenticatedApiTest {
	private static final String MONTH = "budgets?month=2025-01";
	private static final String CATEGORY = "{\"name\":\"Meals\",\"kind\":\"EXPENSE\"}";
	private String bank;
	private String food;

	@BeforeEach
	void setup() throws Exception {
		bank = create(alice,"accounts",randomUUID(),LoanApiTests.BANK);
		food = create(alice,"categories",randomUUID(),CATEGORY);
	}

	private String limit(String value) {
		return "{\"currency\":\"INR\",\"amount\":\"" + value + "\"}";
	}

	private void set(String category, String value) throws Exception {
		call(alice,"budgets/2025-01/"+category,"PUT",randomUUID(),limit(value),200);
	}

	private String spend(String category, String amount) throws Exception {
		return create(alice,"transactions",randomUUID(),"""
				{"kind":"EXPENSE","accountId":"%s","currency":"INR","effectiveDate":"2025-01-31",
				 "amount":"%s","splits":[{"categoryId":"%s","amount":"%s"}]}
				""".formatted(bank,amount,category,amount));
	}

	private JsonNode budget(String category) throws Exception {
		for (var item : get(alice,MONTH).path("budgets")) {
			if (item.path("categoryId").asString().equals(category)) {
				return item;
			}
		}
		throw new AssertionError("Missing budget");
	}

	@Test
	void exactAlertsNeverBlockSpendingAndDoNotCarryForward() throws Exception {
		set(food,"100");
		spend(food,"79.99");
		assertThat(budget(food).path("alert").asString()).isEqualTo("NONE");
		spend(food,"0.01");
		assertThat(budget(food).path("alert").asString()).isEqualTo("AT_80_PERCENT");
		spend(food,"20");
		assertThat(budget(food).path("alert").asString()).isEqualTo("AT_100_PERCENT");
		spend(food,"5.01");
		var result = budget(food);
		assertThat(result.path("overBudget").asString()).isEqualTo("5.01");
		assertThat(result.path("remaining").asString()).isEqualTo("0.00");
		assertThat(get(alice,"budgets?month=2025-02").path("budgets").size()).isZero();
		assertThat(get(alice,"accounts/"+bank).path("balance").asString()).isEqualTo("894.99");
	}

	@Test
	void nestedLimitsIncludeOnlyMatchingSplitsAndReversalsRestateAlerts() throws Exception {
		var child = create(alice,"categories",randomUUID(),"""
				{"name":"Cafe","kind":"EXPENSE","parentId":"%s"}
				""".formatted(food));
		set(food,"10.01");
		set(child,"8");
		var id = create(alice,"transactions",randomUUID(),"""
				{"kind":"EXPENSE","accountId":"%s","currency":"INR","effectiveDate":"2025-01-01","amount":"20",
				 "splits":[{"amount":"8","categoryId":"%s"},{"amount":"12"}]}
				""".formatted(bank,child));
		assertThat(budget(food).path("alert").asString()).isEqualTo("NONE");
		assertThat(budget(child).path("alert").asString()).isEqualTo("AT_100_PERCENT");
		spend(food,"0.01");
		assertThat(budget(food).path("alert").asString()).isEqualTo("AT_80_PERCENT");
		assertThat(budget(child).path("spent").asString()).isEqualTo("8.00");
		create(alice,"transactions/"+id+"/corrections",randomUUID(),"""
				{"action":"REVERSE","reason":"Duplicate"}
				""");
		assertThat(budget(food).path("spent").asString()).isEqualTo("0.01");
		assertThat(budget(child).path("alert").asString()).isEqualTo("NONE");
	}

	@Test
	void refundReducesOnlyReceiptMonthEvenForArchivedCategory() throws Exception {
		set(food,"50");
		call(alice,"budgets/2025-02/"+food,"PUT",randomUUID(),limit("50"),200);
		var id = spend(food,"50");
		call(alice,"categories/"+food,"PUT",randomUUID(),"{\"name\":\"Meals\",\"active\":false}",200);
		create(alice,"refunds",randomUUID(),"""
				{"expenseId":"%s","accountId":"%s","effectiveDate":"2025-02-01","currency":"INR",
				 "amount":"10","splits":[{"categoryId":"%s","amount":"10"}]}
				""".formatted(id,bank,food));
		assertThat(budget(food).path("spent").asString()).isEqualTo("50.00");
		var feb = get(alice,"budgets?month=2025-02").at("/budgets/0");
		assertThat(feb.path("spent").asString()).isEqualTo("-10.00");
		assertThat(feb.path("remaining").asString()).isEqualTo("60.00");
		call(alice,"budgets/2025-01/"+food,"PUT",randomUUID(),limit("10"),400);
	}

	@Test
	void revisionsAreOwnerScopedAndOldRetriesCannotRestorePriorLimits() throws Exception {
		var key = randomUUID();
		var path = "budgets/2025-01/"+food;
		var first = call(alice,path,"PUT",key,limit("10"),200);
		set(food,"25");
		assertThat(call(alice,path,"PUT",key,limit("10"),200)).isEqualTo(first);
		call(alice,path,"PUT",key,limit("15"),409);
		assertThat(budget(food).path("limit").asString()).isEqualTo("25.00");
		call(bob,path,"PUT",key,limit("10"),404);
		assertThat(get(bob,MONTH).path("budgets").size()).isZero();
		for (var bad : List.of("0","-1","1.000")) {
			call(alice,path,"PUT",randomUUID(),limit(bad),400);
		}
		call(alice,"budgets?month=2025-13","GET",key,"",400);
		var income = create(alice,"categories",randomUUID(),CATEGORY.replace("EXPENSE","INCOME"));
		call(alice,"budgets/2025-01/"+income,"PUT",randomUUID(),limit("100"),400);
		assertThatThrownBy(() -> db.update("""
				insert into category_budgets(id,user_id,category_id,month_start,limit_amount)
				values (gen_random_uuid(),?,?,date '2025-01-01',10)
				""",bob.id(),UUID.fromString(food))).isInstanceOf(DataIntegrityViolationException.class);
		assertThat(count("category_budgets")).isEqualTo(2);
		assertThat(count("financial_transactions")).isOne();
	}
}
