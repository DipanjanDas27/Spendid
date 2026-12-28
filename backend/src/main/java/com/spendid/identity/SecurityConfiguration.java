package com.spendid.identity;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

	@Bean
	SecurityFilterChain security(HttpSecurity http, ObjectProvider<TokenService> services, Environment environment) throws Exception {
		var csrf = new CookieCsrfTokenRepository();
		csrf.setCookieCustomizer(cookie -> {
			cookie.sameSite("Lax").httpOnly(true);
			if (environment.matchesProfiles("cloud")) cookie.secure(true);
		});
		http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.csrf(config -> config.csrfTokenRepository(csrf))
			.authorizeHttpRequests(auth -> {
				if (environment.matchesProfiles("release")) {
					auth.requestMatchers(HttpMethod.GET, ReleasePages.ROUTES).permitAll()
						.requestMatchers(HttpMethod.GET, "/index.html", "/assets/**").permitAll();
				}
				auth.requestMatchers(HttpMethod.GET, "/actuator/health", "/api/csrf", "/api/auth/status").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/refresh", "/api/logout").permitAll()
				.requestMatchers("/api/**").authenticated()
				.anyRequest().denyAll();
			})
			.requestCache(cache -> cache.disable())
			.logout(logout -> logout.disable())
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((req, res, ex) -> res.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
				.accessDeniedHandler((req, res, ex) -> res.setStatus(HttpServletResponse.SC_FORBIDDEN)));

		var tokens = services.getIfAvailable();
		if (tokens != null) {
			http.addFilterBefore(new AccessFilter(tokens), AnonymousAuthenticationFilter.class);
			http.oauth2Login(login -> login
				.authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
				.userInfoEndpoint(info -> info.oidcUserService(request -> {
					var token = request.getIdToken();
					return new DefaultOidcUser(List.of(new OidcUserAuthority(token)), token);
				}))
				.successHandler((req, res, auth) -> {
					endHandshake(req);
					var google = (OidcUser) auth.getPrincipal();
					TokenCookies.issue(req, res, tokens.login(google.getIdToken()));
					res.setStatus(HttpServletResponse.SC_SEE_OTHER);
					res.setHeader("Location", "/");
				})
				.failureHandler((req, res, ex) -> {
					endHandshake(req);
					res.setStatus(HttpServletResponse.SC_FORBIDDEN);
				}));
		}
		return http.build();
	}

	private static void endHandshake(HttpServletRequest request) {
		var handshake = request.getSession(false);
		if (handshake != null) {
			handshake.invalidate();
		}
		SecurityContextHolder.clearContext();
	}

	private static final class AccessFilter extends OncePerRequestFilter {
		private final TokenService tokens;

		AccessFilter(TokenService tokens) {
			this.tokens = tokens;
		}

		@Override
		protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
				throws ServletException, IOException {
			tokens.authenticate(TokenCookies.read(request, TokenCookies.ACCESS)).ifPresent(owner -> {
				var context = SecurityContextHolder.createEmptyContext();
				context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(owner, null, List.of()));
				SecurityContextHolder.setContext(context);
			});
			chain.doFilter(request, response);
		}
	}
}
