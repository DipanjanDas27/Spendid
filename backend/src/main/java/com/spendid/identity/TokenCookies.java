package com.spendid.identity;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.util.WebUtils;

final class TokenCookies {
	static final String ACCESS = "spendid_access";
	static final String REFRESH = "spendid_refresh";

	private TokenCookies() {}

	static String read(HttpServletRequest request, String name) {
		var cookie = WebUtils.getCookie(request, name);
		return cookie == null ? "" : cookie.getValue();
	}

	static void issue(HttpServletRequest request, HttpServletResponse response, TokenService.Tokens tokens) {
		var remaining = Duration.between(Instant.now(), tokens.expires());
		write(request, response, ACCESS, tokens.access(), TokenService.ACCESS);
		write(request, response, REFRESH, tokens.refresh(), remaining.isNegative() ? Duration.ZERO : remaining);
	}

	static void clear(HttpServletRequest request, HttpServletResponse response) {
		write(request, response, ACCESS, "", Duration.ZERO);
		write(request, response, REFRESH, "", Duration.ZERO);
	}

	private static void write(HttpServletRequest request, HttpServletResponse response, String name,
			String value, Duration duration) {
		boolean local = "localhost".equals(request.getServerName()) || "127.0.0.1".equals(request.getServerName());
		var cookie = ResponseCookie.from(name, value).path("/api").httpOnly(true)
				.secure(request.isSecure() || !local).sameSite("Lax").maxAge(duration).build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}
}
