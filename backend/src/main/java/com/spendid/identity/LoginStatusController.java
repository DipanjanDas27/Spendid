package com.spendid.identity;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LoginStatusController {
	private final boolean enabled;

	LoginStatusController(ObjectProvider<TokenService> service) {
		enabled = service.getIfAvailable() != null;
	}

	record Status(boolean googleEnabled, boolean hasRefreshCookie) {}

	@GetMapping("/api/auth/status")
	Status status(HttpServletRequest request) {
		return new Status(enabled, !TokenCookies.read(request, TokenCookies.REFRESH).isBlank());
	}
}
