package com.spendid.identity;

import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("google")
class SessionController {

	private final CurrentOwner owner;
	private final TokenService tokens;

	SessionController(CurrentOwner owner, TokenService tokens) {
		this.owner = owner;
		this.tokens = tokens;
	}

	record SessionView(UUID userId, String csrfHeader, String csrfToken) {}
	record CsrfView(String csrfHeader, String csrfToken) {}

	@GetMapping("/api/csrf")
	CsrfView csrf(CsrfToken csrf) {
		return new CsrfView(csrf.getHeaderName(), csrf.getToken());
	}

	@GetMapping("/api/session")
	SessionView session(CsrfToken csrf) {
		return new SessionView(owner.requireId(), csrf.getHeaderName(), csrf.getToken());
	}

	@PostMapping("/api/refresh")
	void refresh(HttpServletRequest request, HttpServletResponse response) {
		var next = tokens.rotate(TokenCookies.read(request, TokenCookies.REFRESH));
		if (next.isEmpty()) {
			TokenCookies.clear(request, response);
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			return;
		}
		TokenCookies.issue(request, response, next.get());
		response.setStatus(HttpServletResponse.SC_NO_CONTENT);
	}

	@PostMapping("/api/logout")
	void logout(HttpServletRequest request, HttpServletResponse response) {
		tokens.logout(TokenCookies.read(request, TokenCookies.ACCESS), TokenCookies.read(request, TokenCookies.REFRESH));
		TokenCookies.clear(request, response);
		response.setStatus(HttpServletResponse.SC_NO_CONTENT);
	}
}
