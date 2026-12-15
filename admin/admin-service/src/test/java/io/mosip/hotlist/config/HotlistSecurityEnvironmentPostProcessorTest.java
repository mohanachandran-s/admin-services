package io.mosip.hotlist.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import io.mosip.mergedadmin.security.AdminAudienceCapture;
import io.mosip.pms.config.PmsConfigEnvironmentPostProcessor;
import io.mosip.pms.config.PmsSecurityEnvironmentPostProcessor;

/**
 * HOTLIST-INTO-ADMIN batch D (DESIGN section 4a.2, N1, R3-C4): the adapter settings the hotlist security
 * post-processor adds.
 */
class HotlistSecurityEnvironmentPostProcessorTest {

	@Test
	void audienceIsTheCurrentAdapterListPlusHotlistAndTheGuardIsOn() {
		StandardEnvironment host = environment(Map.of("spring.application.name", "admin-service",
				"auth.server.admin.allowed.audience", "mosip-admin-client",
				HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, "mosip-hotlist-client, mosip-ida-client"));

		HotlistSecurityEnvironmentPostProcessor.apply(host);

		assertEquals("mosip-admin-client,mosip-hotlist-client,mosip-ida-client",
				host.getProperty("auth.server.admin.allowed.audience.admin-service"));
		assertEquals("mosip-admin-client", host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("true", host.getProperty(HotlistSecurityEnvironmentPostProcessor.GUARD_ENABLED));
		assertEquals("mosip-hotlist-client,mosip-ida-client",
				host.getProperty(HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE));
		assertEquals("true", host.getProperty(HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE_VALIDATE));
		assertEquals(HotlistSecurityEnvironmentPostProcessor.SOURCE_NAME,
				host.getPropertySources().iterator().next().getName());
	}

	@Test
	void pmsUnionIsKeptUnderThePlainKeyWithoutApplicationName() {
		StandardEnvironment host = environment(Map.of("auth.server.admin.allowed.audience", "a",
				HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, "h",
				HotlistSecurityEnvironmentPostProcessor.AUDIENCE_CLAIM_VALIDATE, "false"));
		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of("auth.server.admin.allowed.audience", "p")));

		HotlistSecurityEnvironmentPostProcessor.apply(host);

		assertEquals("a,p,h", host.getProperty("auth.server.admin.allowed.audience"));
		assertEquals("a", host.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("false", host.getProperty(HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE_VALIDATE));
	}

	/** N1: standalone hotlist's no-auth paths are appended to the current list, PMS's included. */
	@Test
	void noAuthPathsAppended() {
		StandardEnvironment host = environment(Map.of("mosip.global.end-points[0]", "/**/actuator/**",
				"mosip.global.end-points[1]", "/v1/admin/login/**"));
		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of()));

		HotlistSecurityEnvironmentPostProcessor.apply(host);

		List<String> endPoints = Binder.get(host).bind("mosip.global.end-points", Bindable.listOf(String.class))
				.orElse(List.of());
		assertEquals(List.of("/**/actuator/**", "/v1/admin/login/**"), endPoints.subList(0, 2));
		assertTrue(endPoints.contains("/v1/partnermanager/actuator/**"));
		assertEquals(List.of("/v1/hotlist/actuator/**", "/v1/hotlist/v3/api-docs", "/v1/hotlist/v3/api-docs/**",
				"/v1/hotlist/swagger-ui.html"), endPoints.subList(endPoints.size() - 4, endPoints.size()));
	}

	@Test
	void runsOnceAndOnlyWithTheModuleOn() {
		HotlistSecurityEnvironmentPostProcessor postProcessor = new HotlistSecurityEnvironmentPostProcessor();

		StandardEnvironment off = environment(Map.of(HotlistModuleImportConfig.ENABLED_PROPERTY, "false"));
		postProcessor.postProcessEnvironment(off, null);
		assertFalse(off.getPropertySources().contains(HotlistSecurityEnvironmentPostProcessor.SOURCE_NAME));
		assertFalse(off.getPropertySources().contains(AdminAudienceCapture.SOURCE_NAME));

		StandardEnvironment on = environment(Map.of());
		postProcessor.postProcessEnvironment(on, null);
		assertTrue(on.getPropertySources().contains(HotlistSecurityEnvironmentPostProcessor.SOURCE_NAME));
		int sources = on.getPropertySources().size();
		postProcessor.postProcessEnvironment(on, null);
		assertEquals(sources, on.getPropertySources().size());
	}

	/** R3-C4: config check, then PMS security, then hotlist security; spring.factories registers both. */
	@Test
	void orderAfterConfigAndPmsSecurity() throws IOException {
		assertTrue(HotlistConfigEnvironmentPostProcessor.ORDER < PmsSecurityEnvironmentPostProcessor.ORDER);
		assertTrue(PmsSecurityEnvironmentPostProcessor.ORDER < HotlistSecurityEnvironmentPostProcessor.ORDER);
		assertEquals(PmsConfigEnvironmentPostProcessor.ORDER, new HotlistConfigEnvironmentPostProcessor().getOrder());
		assertEquals(PmsSecurityEnvironmentPostProcessor.ORDER + 1,
				new HotlistSecurityEnvironmentPostProcessor().getOrder());

		Properties factories = new Properties();
		factories.load(new StringReader(Files.readString(SPRING_FACTORIES, StandardCharsets.ISO_8859_1)));
		List<String> registered = AdminAudienceCapture
				.csv(factories.getProperty(EnvironmentPostProcessor.class.getName()));
		assertEquals(List.of(PmsConfigEnvironmentPostProcessor.class.getName(),
				PmsSecurityEnvironmentPostProcessor.class.getName(), HotlistConfigEnvironmentPostProcessor.class.getName(),
				HotlistSecurityEnvironmentPostProcessor.class.getName()), registered);
	}

	private static final Path SPRING_FACTORIES = Paths.get("src", "main", "resources", "META-INF", "spring.factories");

	private static StandardEnvironment environment(Map<String, Object> properties) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new MapPropertySource("test", new LinkedHashMap<>(properties)));
		return environment;
	}
}
