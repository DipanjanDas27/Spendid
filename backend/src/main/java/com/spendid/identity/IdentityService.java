package com.spendid.identity;

import java.time.LocalDate;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IdentityService implements CurrentOwner {

	private static final String GOOGLE = "https://accounts.google.com";
	private final JdbcTemplate db;

	IdentityService(JdbcTemplate db) {
		this.db = db;
	}

	// Called after Spring Security validates the ID token. Serialize concurrent first logins.
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID admit(OidcIdToken token) {
		String subject = token.getSubject();
		if (!GOOGLE.equals(token.getClaimAsString("iss")) || subject == null || subject.isBlank()) {
			throw new OAuth2AuthenticationException("access_denied");
		}
		db.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, subject);
		var existing = db.query("""
				select user_id, disabled_at from external_identities
				where issuer=? and subject=? for update
				""", (rs, row) -> {
			if (rs.getTimestamp("disabled_at") != null) {
				throw new OAuth2AuthenticationException("access_denied");
			}
			return rs.getObject("user_id", UUID.class);
		}, GOOGLE, subject);
		if (!existing.isEmpty()) {
			return existing.getFirst();
		}

		var owner = UUID.randomUUID();
		db.update("insert into users(id) values (?)", owner);
		db.update("insert into external_identities(user_id, issuer, subject) values (?, ?, ?)",
				owner, GOOGLE, subject);
		return owner;
	}

	@Override
	public LocalDate today() {
		return db.queryForObject("select (current_timestamp at time zone time_zone)::date from users where id=?",
				LocalDate.class, requireId());
	}

	@Override
	public UUID requireId() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UUID owner) {
			return owner;
		}
		throw new AccessDeniedException("Active owner required");
	}
}
