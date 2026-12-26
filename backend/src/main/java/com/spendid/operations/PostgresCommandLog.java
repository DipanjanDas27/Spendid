package com.spendid.operations;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.function.Consumer;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
class PostgresCommandLog implements CommandLog {
	private final CurrentOwner owner;
	private final JdbcTemplate db;
	private final ObjectMapper mapper;

	PostgresCommandLog(CurrentOwner owner, JdbcTemplate db, ObjectMapper mapper) {
		this.owner = owner;
		this.db = db;
		this.mapper = mapper;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Result execute(Operation operation, UUID key, UUID resourceId, Object request, Consumer<byte[]> mutation) {
		UUID user = owner.requireId();
		byte[] fingerprint = digest(mapper.writeValueAsBytes(request));
		// PostgreSQL waits for a competing insert to commit or roll back before returning.
		int inserted = db.update("""
				insert into command_receipts(user_id, operation, request_key, fingerprint, resource_id)
				values (?,?,?,?,?) on conflict (user_id, operation, request_key) do nothing
				""", user, operation.name(), key, fingerprint, resourceId);
		if (inserted == 1) {
			mutation.accept(fingerprint);
			return new Result(resourceId);
		}
		return db.queryForObject("""
				select fingerprint, resource_id from command_receipts
				where user_id=? and operation=? and request_key=?
				""", (rs, row) -> {
			if (!MessageDigest.isEqual(fingerprint, rs.getBytes("fingerprint"))) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key already used for another request");
			}
			return new Result(rs.getObject("resource_id", UUID.class));
		}, user, operation.name(), key);
	}

	private static byte[] digest(byte[] input) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(input);
		}
		catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}
}
