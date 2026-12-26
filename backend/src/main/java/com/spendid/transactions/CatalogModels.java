package com.spendid.transactions;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

final class CatalogModels {
	private CatalogModels() {}

	enum Kind { INCOME, EXPENSE }
	record NewCategory(@NotBlank @Size(max = 150) String name, @NotNull Kind kind, @Nullable UUID parentId) {}
	record Category(UUID id, String name, Kind kind, @Nullable UUID parentId, boolean active) {}
	record NewPayee(@NotBlank @Size(max = 200) String name, @Nullable @Size(max = 30) String type) {}
	record Payee(UUID id, String name, @Nullable String type, boolean active) {}
	record EditCategory(@NotBlank @Size(max = 150) String name, @NotNull Boolean active) {}
	record EditPayee(@NotBlank @Size(max = 200) String name, @Nullable @Size(max = 30) String type,
			@NotNull Boolean active) {}
}
