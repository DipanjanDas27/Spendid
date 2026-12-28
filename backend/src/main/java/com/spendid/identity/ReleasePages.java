package com.spendid.identity;

import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@Profile("release")
class ReleasePages implements WebMvcConfigurer {
	static final String[] ROUTES = {"/", "/dashboard", "/reports", "/accounts", "/transactions",
			"/categories", "/payees", "/events", "/loans", "/planning", "/imports"};

	@Override
	public void addViewControllers(ViewControllerRegistry registry) {
		for (String route : ROUTES) {
			registry.addViewController(route).setViewName("forward:/index.html");
		}
	}
}
