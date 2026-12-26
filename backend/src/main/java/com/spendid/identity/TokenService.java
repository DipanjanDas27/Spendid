package com.spendid.identity;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("google")
class TokenService {

	static final Duration ACCESS = Duration.ofMinutes(10);
	private static final Duration LIFETIME = Duration.ofDays(14);
	private static final String ISSUER = "spendid";
	private final JdbcTemplate db;
	private final IdentityService identities;
	private final NimbusJwtEncoder encoder;
	private final NimbusJwtDecoder decoder;

	TokenService(JdbcTemplate db, IdentityService identities, @Value("${SPENDID_JWT_KEY}") String secret) {
		this.db = db;
		this.identities = identities;
		byte[] bytes = Base64.getDecoder().decode(secret);
		if (bytes.length < 32) {
			throw new IllegalArgumentException("SPENDID_JWT_KEY requires at least 32 random bytes in Base64");
		}
		var key = new SecretKeySpec(bytes, "HmacSHA256");
		encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
		decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
	}

	record Tokens(String access, String refresh, Instant expires) {
		@Override public String toString() { return "[redacted]"; }
	}
	private record Claims(UUID owner, UUID grant, UUID id, Instant expires) {}

	@Transactional
	public Tokens login(OidcIdToken google) {
		var owner = identities.admit(google);
		var grant = UUID.randomUUID();
		var refresh = UUID.randomUUID();
		var expires = Instant.now().plus(LIFETIME);
		db.update("insert into login_grants(id,user_id,refresh_id,expires_at) values (?,?,?,?)",
				grant, owner, refresh, Timestamp.from(expires));
		return issue(owner, grant, refresh, expires);
	}

	private Tokens issue(UUID owner, UUID grant, UUID refresh, Instant expires) {
		var end = Instant.now().plus(ACCESS);
		return new Tokens(sign(owner, grant, UUID.randomUUID(), "access", end.isBefore(expires) ? end : expires),
				sign(owner, grant, refresh, "refresh", expires), expires);
	}

	private String sign(UUID owner, UUID grant, UUID id, String purpose, Instant expires) {
		var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(owner.toString()).id(id.toString())
				.audience(List.of("spendid-" + purpose)).claim("sid", grant.toString())
				.issuedAt(Instant.now()).expiresAt(expires).build();
		return encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
	}

	private Optional<Claims> verify(String raw, String purpose) {
		if (raw.isBlank()) {
			return Optional.empty();
		}
		try {
			var jwt = decoder.decode(raw);
			if (!List.of("spendid-" + purpose).equals(jwt.getAudience()) || jwt.getExpiresAt() == null
					|| !jwt.getExpiresAt().isAfter(Instant.now()) || jwt.getSubject() == null
					|| jwt.getId() == null || !jwt.hasClaim("sid")) {
				return Optional.empty();
			}
			return Optional.of(new Claims(UUID.fromString(jwt.getSubject()),
					UUID.fromString(jwt.getClaimAsString("sid")), UUID.fromString(jwt.getId()), jwt.getExpiresAt()));
		}
		catch (JwtException | IllegalArgumentException ex) {
			return Optional.empty();
		}
	}

	Optional<UUID> authenticate(String access) {
		return verify(access, "access").flatMap(c -> db.query("""
				select g.user_id from login_grants g join external_identities e using (user_id)
				where g.id=? and g.user_id=? and g.revoked_at is null and g.expires_at > now()
				and e.disabled_at is null
				""", (rs, row) -> rs.getObject(1, UUID.class), c.grant(), c.owner()).stream().findFirst());
	}

	@Transactional
	public Optional<Tokens> rotate(String raw) {
		return verify(raw, "refresh").flatMap(c -> {
			var next = UUID.randomUUID();
			int changed = db.update("""
					update login_grants set refresh_id=? where id=? and user_id=? and refresh_id=?
					and revoked_at is null and expires_at > now()
					""", next, c.grant(), c.owner(), c.id());
			if (changed == 0) {
				// Return normally so revocation commits even when the caller receives 401.
				revoke(c);
				return Optional.empty();
			}
			return Optional.of(issue(c.owner(), c.grant(), next, c.expires()));
		});
	}

	@Transactional
	public void logout(String access, String refresh) {
		verify(refresh, "refresh").ifPresent(this::revoke);
		verify(access, "access").ifPresent(this::revoke);
	}

	private void revoke(Claims c) {
		db.update("update login_grants set revoked_at=now() where id=? and user_id=? and revoked_at is null",
				c.grant(), c.owner());
	}
}
