package com.spendid.imports;

import static com.spendid.imports.StatementReader.invalid;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import com.spendid.accounts.api.StatementAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.imports.ImportModels.*;
import com.spendid.operations.api.CommandLog.Result;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/imports")
class ImportController {
	private final StatementAccounts accounts;
	private final CurrentOwner owner;
	private final ImportService imports;

	ImportController(StatementAccounts accounts, CurrentOwner owner, ImportService imports) {
		this.accounts = accounts;
		this.owner = owner;
		this.imports = imports;
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	Result upload(@RequestHeader("Idempotency-Key") UUID key, @RequestParam UUID accountId,
			@RequestPart("file") MultipartFile file, @Valid @RequestPart("mapping") Mapping mapping) {
		var opened = accounts.openedOn(accountId);
		var name = file.getOriginalFilename();
		if (file.isEmpty() || file.getSize() > 1024 * 1024 || name == null || name.isBlank() || name.length() > 255
				|| name.contains("/") || name.contains("\\") || name.chars().anyMatch(Character::isISOControl)) {
			throw invalid("Provide a statement filename and a nonempty file up to 1 MiB");
		}
		try {
			var bytes = file.getBytes();
			// Parse only after ownership checks, outside the transaction that writes the batch.
			var parsed = new StatementParser(mapping, opened, owner.today()).parse(bytes, name);
			return imports.stage(accountId, key, name, bytes, mapping, parsed);
		} catch (IOException ex) {
			throw invalid("Cannot read uploaded statement");
		}
	}

	@GetMapping
	List<Batch> list() {
		return imports.list();
	}

	@GetMapping("/{id}")
	Detail detail(@PathVariable UUID id, @RequestParam(defaultValue = "50") int limit,
			@RequestParam(defaultValue = "0") int offset) {
		return imports.detail(id, limit, offset);
	}
}
