package com.spendid.transactions;

import java.util.List;
import java.util.UUID;

import com.spendid.transactions.CatalogModels.NewCategory;
import com.spendid.transactions.CatalogModels.Category;
import com.spendid.transactions.CatalogModels.NewPayee;
import com.spendid.transactions.CatalogModels.Payee;
import com.spendid.transactions.CatalogModels.EditCategory;
import com.spendid.transactions.CatalogModels.EditPayee;
import com.spendid.operations.api.CommandLog.Result;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class CatalogController {
	private final CatalogService catalog;

	CatalogController(CatalogService catalog) {
		this.catalog = catalog;
	}

	@GetMapping("/categories")
	List<Category> categories() {
		return catalog.categories();
	}

	@PostMapping("/categories")
	@ResponseStatus(HttpStatus.CREATED)
	Result createCategory(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody NewCategory body) {
		return catalog.createCategory(key, body);
	}

	@PutMapping("/categories/{id}")
	Result editCategory(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody EditCategory body) {
		return catalog.editCategory(id, key, body);
	}

	@GetMapping("/payees")
	List<Payee> payees() {
		return catalog.payees();
	}

	@PostMapping("/payees")
	@ResponseStatus(HttpStatus.CREATED)
	Result createPayee(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody NewPayee body) {
		return catalog.createPayee(key, body);
	}

	@PutMapping("/payees/{id}")
	Result editPayee(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody EditPayee body) {
		return catalog.editPayee(id, key, body);
	}
}
