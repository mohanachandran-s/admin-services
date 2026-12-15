package io.mosip.hotlist.config;

import java.util.List;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import io.mosip.mergedadmin.security.AdminAudienceCapture;
import io.mosip.pms.config.PmsConfigEnvironmentPostProcessor;

/**
 * Stops the start of admin-service when a required hotlist setting is missing (DESIGN section 5, C8).
 * <p>
 * The hotlist settings are copied from {@code hotlist-default.properties} into {@code admin-default.properties}.
 * Only the presence of a key is checked, and that {@value HotlistSecurityEnvironmentPostProcessor#ALLOWED_AUDIENCES}
 * is not blank; no value is printed. With the hotlist module off
 * ({@value HotlistModuleImportConfig#ENABLED_PROPERTY}{@code =false}) nothing is checked. Follows
 * {@link PmsConfigEnvironmentPostProcessor}.
 * </p>
 * Registered in {@code META-INF/spring.factories}; runs right after ConfigData, before
 * {@link HotlistSecurityEnvironmentPostProcessor}.
 */
public class HotlistConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	/** Runs directly after the host's ConfigData processing, as the PMS check does. */
	public static final int ORDER = PmsConfigEnvironmentPostProcessor.ORDER;

	/** The settings hotlist needs, with no default (the datasource password comes from an environment variable). */
	public static final List<String> REQUIRED_KEYS = List.of("mosip.hotlist.datasource.url",
			"mosip.hotlist.datasource.username", "mosip.hotlist.datasource.password",
			"mosip.hotlist.datasource.driverClassName", "mosip.hotlist.topic-to-publish", "mosip.hotlist.crypto.app-id",
			"mosip.hotlist.crypto.ref-id", "mosip.hotlist.allowedIdTypes", "mosip.hotlist.cleanup-schedule.init-delay",
			"mosip.hotlist.cleanup-schedule.fixed-rate", "mosip.hotlist.audit.rest.uri",
			"mosip.hotlist.audit.rest.httpMethod", "mosip.hotlist.audit.rest.headers.mediaType",
			"mosip.hotlist.encryptor.rest.uri", "mosip.hotlist.encryptor.rest.httpMethod",
			"mosip.hotlist.encryptor.rest.headers.mediaType", "mosip.hotlist.decryptor.rest.uri",
			"mosip.hotlist.decryptor.rest.httpMethod", "mosip.hotlist.decryptor.rest.headers.mediaType",
			"mosip.role.admin.hotlist.postHotlistBlock", "mosip.role.admin.hotlist.getHotlistStatus",
			"mosip.role.admin.hotlist.postHotlistUnblock", HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES);

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		if (!environment.getProperty(HotlistModuleImportConfig.ENABLED_PROPERTY, Boolean.class, Boolean.TRUE)) {
			return;
		}
		List<String> missing = REQUIRED_KEYS.stream().filter(key -> !environment.containsProperty(key)).toList();
		if (!missing.isEmpty()) {
			throw new IllegalStateException("Hotlist settings are missing from admin-default.properties: "
					+ String.join(", ", missing) + ". Set them, or " + HotlistModuleImportConfig.ENABLED_PROPERTY
					+ "=false; see docs/hotlist/upgrade-hotlist-into-admin-service.md.");
		}
		// A list without one non-blank entry ("", " , ") would make the audience guard reject every caller of
		// /v1/hotlist (FCR-4, FCR2-1); it is parsed as the guard parses it.
		if (AdminAudienceCapture.csv(environment.getProperty(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES))
				.isEmpty()) {
			throw new IllegalStateException("Hotlist setting " + HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES
					+ " is blank in admin-default.properties. Set the token audiences hotlist accepts, or "
					+ HotlistModuleImportConfig.ENABLED_PROPERTY
					+ "=false; see docs/hotlist/upgrade-hotlist-into-admin-service.md.");
		}
	}
}
