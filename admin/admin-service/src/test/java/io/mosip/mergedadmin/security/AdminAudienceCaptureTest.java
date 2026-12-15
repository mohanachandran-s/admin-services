package io.mosip.mergedadmin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import io.mosip.hotlist.config.HotlistSecurityEnvironmentPostProcessor;
import io.mosip.pms.config.PmsSecurityEnvironmentPostProcessor;

/**
 * HOTLIST-INTO-ADMIN batch D (DESIGN section 4a.1): admin's allowed audience is captured once, before any module's
 * union, with the adapter's key resolution, so admin's rule is the same whichever module runs first.
 */
class AdminAudienceCaptureTest {

	private static final String ADMIN = "mosip-admin-client,mosip-regproc-client";

	@Test
	void writeOnce() {
		StandardEnvironment host = environment(Map.of("auth.server.admin.allowed.audience", ADMIN));
		AdminAudienceCapture.capture(host);
		host.getPropertySources().addFirst(new MapPropertySource("later",
				Map.of("auth.server.admin.allowed.audience", "changed", "auth.server.admin.audience.claim.validate", "false")));

		AdminAudienceCapture.capture(host);

		assertEquals(ADMIN, host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("true", host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE_VALIDATE));
		assertEquals(1, host.getPropertySources().stream()
				.filter(source -> AdminAudienceCapture.SOURCE_NAME.equals(source.getName())).count());
		assertSame(host.getPropertySources().get(AdminAudienceCapture.SOURCE_NAME),
				host.getPropertySources().stream().reduce((first, second) -> second).orElseThrow(),
				"added last: it overrides nothing");
	}

	@Test
	void pmsThenHotlistEqualsHotlistThenPms() {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("spring.application.name", "admin-service");
		settings.put("auth.server.admin.allowed.audience", ADMIN);
		settings.put(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, "mosip-hotlist-client");
		StandardEnvironment pms = environment(Map.of("auth.server.admin.allowed.audience", "mosip-pms-client"));

		StandardEnvironment pmsFirst = environment(settings);
		PmsSecurityEnvironmentPostProcessor.apply(pmsFirst, pms);
		HotlistSecurityEnvironmentPostProcessor.apply(pmsFirst);

		StandardEnvironment hotlistFirst = environment(settings);
		HotlistSecurityEnvironmentPostProcessor.apply(hotlistFirst);
		PmsSecurityEnvironmentPostProcessor.apply(hotlistFirst, pms);

		assertEquals(ADMIN, pmsFirst.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals(ADMIN, hotlistFirst.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("mosip-admin-client,mosip-regproc-client,mosip-pms-client,mosip-hotlist-client",
				pmsFirst.getProperty("auth.server.admin.allowed.audience.admin-service"));
		assertTrue(hotlistFirst.getProperty("auth.server.admin.allowed.audience.admin-service")
				.contains("mosip-hotlist-client"));
	}

	@Test
	void suffixedKey() {
		StandardEnvironment host = environment(Map.of("spring.application.name", "admin-service,other",
				"auth.server.admin.allowed.audience", "plain", "auth.server.admin.allowed.audience.admin-service", " own , x ",
				"auth.server.admin.audience.claim.validate", "false"));

		AdminAudienceCapture.capture(host);

		assertEquals("own,x", host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("false", host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE_VALIDATE));
		assertEquals("auth.server.admin.allowed.audience.admin-service", AdminAudienceCapture.audienceKey("admin-service"));
	}

	@Test
	void plainKey() {
		StandardEnvironment named = environment(Map.of("spring.application.name", "admin-service",
				"auth.server.admin.allowed.audience", "plain"));
		AdminAudienceCapture.capture(named);
		assertEquals("plain", named.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));

		StandardEnvironment unnamed = environment(Map.of("auth.server.admin.allowed.audience", "a,b"));
		AdminAudienceCapture.capture(unnamed);
		assertEquals("a,b", unnamed.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertNull(AdminAudienceCapture.applicationName(unnamed));
		assertEquals("auth.server.admin.allowed.audience", AdminAudienceCapture.audienceKey(null));

		StandardEnvironment none = environment(Map.of());
		AdminAudienceCapture.capture(none);
		assertEquals("", none.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
	}

	/** R3-C4: PMS on without any {@code pms.} setting: the PMS post-processor is a no-op and hotlist captures. */
	@Test
	void pmsEnabledWithoutPmsKeys() {
		StandardEnvironment host = environment(Map.of("spring.application.name", "admin-service",
				"auth.server.admin.allowed.audience", ADMIN, "mosip.admin.module.pms.enabled", "true",
				HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, "mosip-hotlist-client"));

		new PmsSecurityEnvironmentPostProcessor().postProcessEnvironment(host, null);
		assertFalse(host.getPropertySources().contains(AdminAudienceCapture.SOURCE_NAME));
		new HotlistSecurityEnvironmentPostProcessor().postProcessEnvironment(host, null);

		assertEquals(ADMIN, host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertNull(host.getProperty(ModuleAudienceGuardConfig.PMS_GUARD));
		assertEquals("true", host.getProperty(ModuleAudienceGuardConfig.HOTLIST_GUARD));
	}

	@Test
	void listHelpers() {
		assertEquals(List.of(), AdminAudienceCapture.csv(" "));
		assertEquals(List.of(), AdminAudienceCapture.csv(null));
		assertEquals(List.of("a", "b", "c"), AdminAudienceCapture.union(List.of("a", "b"), List.of("b", "c")));
	}

	private static StandardEnvironment environment(Map<String, Object> properties) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new MapPropertySource("test", new LinkedHashMap<>(properties)));
		return environment;
	}
}
