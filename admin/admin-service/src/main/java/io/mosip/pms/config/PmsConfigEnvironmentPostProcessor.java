/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.util.List;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Stops the start of admin-service when a required partner-management setting is missing (CONFIG_DESIGN section 5).
 * <p>
 * The partner-management settings live in {@code admin-default.properties}; those in {@link #REQUIRED_KEYS} need the
 * prefix {@value PmsCodeEnvironment#PREFIX}, because admin has another value under the plain name. Without this check
 * an environment that moved its settings only in part would connect PMS to admin's database with admin's user.
 * Only the presence of a key is checked; no value is resolved or printed. With the PMS module off
 * ({@value PmsModuleImportConfig#ENABLED_PROPERTY}{@code =false}) nothing is checked.
 * </p>
 * Registered in {@code META-INF/spring.factories}; runs right after ConfigData, so the config server's settings are
 * there.
 */
public class PmsConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	/** Runs directly after the host's ConfigData processing. */
	public static final int ORDER = ConfigDataEnvironmentPostProcessor.ORDER + 1;

	/** Application name of PMS in tokens, audiences and policy schema URLs. */
	public static final String APPLICATION_NAME = "partner-management";

	/** Plain names of the settings that must be present with the prefix {@value PmsCodeEnvironment#PREFIX}. */
	public static final List<String> REQUIRED_KEYS = List.of("javax.persistence.jdbc.url",
			"javax.persistence.jdbc.user", "javax.persistence.jdbc.password", "hibernate.show_sql",
			"hibernate.format_sql", "auth.allowed.urls", "auth.server.admin.allowed.audience",
			"auth.server.admin.audience.claim.validate",
			"mosip.security.csrf-enable", "mosip.iam.adapter.clientid", "mosip.iam.adapter.clientsecret",
			"mosip.iam.adapter.appid", "mosip.iam.adapter.validate-expiry-check-rate",
			"mosip.iam.adapter.renewal-before-expiry-interval", "mosip.iam.module.clientID",
			"mosip.iam.module.clientsecret", "mosip.iam.module.redirecturi", "mosip.iam.authorization_endpoint",
			"mosip.iam.token_endpoint", "mosip.iam.admin-url", "mosip.iam.open-id-url",
			"mosip.iam.realm.operations.base-url", "masterdata.registerdevice.timestamp.validate",
			"mosip.kernel.sign-url", "mosip.kernel.xsdstorage-uri");

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		if (!environment.getProperty(PmsModuleImportConfig.ENABLED_PROPERTY, Boolean.class, Boolean.TRUE)) {
			return;
		}
		List<String> missing = REQUIRED_KEYS.stream().map(PmsCodeEnvironment.PREFIX::concat)
				.filter(key -> !environment.containsProperty(key)).toList();
		if (!missing.isEmpty()) {
			throw new IllegalStateException("Partner management settings are missing from admin-default.properties: "
					+ String.join(", ", missing)
					+ ". partner-management-default.properties is no longer read; see the release notes.");
		}
	}
}
