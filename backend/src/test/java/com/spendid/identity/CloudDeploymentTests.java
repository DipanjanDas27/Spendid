package com.spendid.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@ActiveProfiles({"test","google","cloud"})
@TestPropertySource(properties = {"FRONTEND_HOST=spendid-test.vercel.app", "SPENDID_AI_PROVIDER=OFF"})
class CloudDeploymentTests extends AuthenticatedApiTest {
	@Test
	void sendsGoogleBackThroughVercelAndKeepsBackendPrivate() throws Exception {
		var login = getPath("/oauth2/authorization/google");
		assertThat(login.statusCode()).isEqualTo(302);
		assertThat(URI.create(login.headers().firstValue("location").orElseThrow()).getQuery())
				.contains("redirect_uri=https://spendid-test.vercel.app/login/oauth2/code/google");
		for (var response : java.util.List.of(login, getPath("/api/csrf"))) {
			assertThat(response.headers().allValues("set-cookie")).anySatisfy(cookie ->
					assertThat(cookie).contains("Secure", "HttpOnly").doesNotContain("Domain="));
		}
		assertThat(getPath("/dashboard").statusCode()).isEqualTo(401);
		assertThat(getPath("/api/accounts").statusCode()).isEqualTo(401);
	}

	private HttpResponse<Void> getPath(String path) throws Exception {
		return http.send(HttpRequest.newBuilder(uri("").resolve(path)).build(), HttpResponse.BodyHandlers.discarding());
	}
}
