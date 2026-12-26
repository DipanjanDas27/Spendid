package com.spendid.accounts;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.spendid.transactions.api.AccountLedger.Asset;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

final class AccountModels {
	private AccountModels() {}

	record Create(@NotBlank @Size(max = 150) String name, @NotNull Asset kind,
			@NotNull LocalDate openedOn, @NotNull @Pattern(regexp = "INR") String currency,
			@NotNull JsonNode openingBalance) {}
	record Update(@NotBlank @Size(max = 150) String name, @NotNull Boolean active) {}
	record Account(UUID id, String name, Asset kind, LocalDate openedOn, boolean active,
			String currency, String balance, boolean negativeBalance) {}
	record Overview(List<Account> accounts, String currency, String totalBalance) {}
}
