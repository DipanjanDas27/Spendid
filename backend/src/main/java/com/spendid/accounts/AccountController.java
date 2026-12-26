package com.spendid.accounts;

import java.util.UUID;

import com.spendid.accounts.AccountModels.Create;
import com.spendid.accounts.AccountModels.Update;
import com.spendid.accounts.AccountModels.Account;
import com.spendid.accounts.AccountModels.Overview;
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
@RequestMapping("/api/accounts")
class AccountController {
	private final AccountService accounts;

	AccountController(AccountService accounts) {
		this.accounts = accounts;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Result create(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Create body) {
		return accounts.create(key, body);
	}

	@PutMapping("/{id}")
	Result update(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Update body) {
		return accounts.update(id, key, body);
	}

	@GetMapping
	Overview list() {
		return accounts.list();
	}

	@GetMapping("/{id}")
	Account get(@PathVariable UUID id) {
		return accounts.get(id);
	}
}
