package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import io.mosip.pms.common.config.CsrfRequestHandlerConfig;
import io.mosip.pms.config.PmsConfigEnvironmentPostProcessor;

/**
 * PMS-INTO-ADMIN batch 13: the adapter settings {@link PmsSecurityEnvironmentPostProcessor} gives
 * the merged application (DESIGN security_advice).
 */
public class PmsSecurityEnvironmentPostProcessorTest {

	@Test
	public void audienceIsTheUnionAndEachServiceKeepsItsOwnList() {
		StandardEnvironment host = environment(Map.of("spring.application.name", "admin-service,extra",
				"auth.server.admin.allowed.audience", "mosip-admin-client, mosip-regproc-client"));
		StandardEnvironment pms = environment(Map.of("auth.server.admin.allowed.audience",
				"mosip-pms-client,mosip-regproc-client", "auth.server.admin.allowed.audience.partner-management",
				"mosip-pms-client,mosip-ida-client"));

		PmsSecurityEnvironmentPostProcessor.apply(host, pms);

		assertEquals("mosip-admin-client,mosip-regproc-client,mosip-pms-client,mosip-ida-client",
				host.getProperty("auth.server.admin.allowed.audience.admin-service"));
		assertEquals("mosip-admin-client,mosip-regproc-client",
				host.getProperty(PmsSecurityEnvironmentPostProcessor.ADMIN_AUDIENCE));
		assertEquals("mosip-pms-client,mosip-ida-client", host.getProperty(PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE));
		assertEquals("true", host.getProperty(PmsSecurityEnvironmentPostProcessor.GUARD_ENABLED));
		assertEquals("true", host.getProperty(PmsSecurityEnvironmentPostProcessor.ADMIN_AUDIENCE_VALIDATE));
		assertEquals("true", host.getProperty(PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE_VALIDATE));
		assertNull("same switch on both sides stays as it is", host.getPropertySources()
				.get(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME).getProperty("auth.server.admin.audience.claim.validate"));
	}

	@Test
	public void applicationSuffixedAdminAudienceWinsAndNoApplicationNameUsesThePlainKey() {
		StandardEnvironment host = environment(Map.of("spring.application.name", "admin-service",
				"auth.server.admin.allowed.audience", "plain", "auth.server.admin.allowed.audience.admin-service", "own"));
		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of()));
		assertEquals("own", host.getProperty(PmsSecurityEnvironmentPostProcessor.ADMIN_AUDIENCE));
		assertEquals("own", host.getProperty("auth.server.admin.allowed.audience.admin-service"));

		StandardEnvironment unnamed = environment(Map.of("auth.server.admin.allowed.audience", "a"));
		PmsSecurityEnvironmentPostProcessor.apply(unnamed, environment(Map.of("auth.server.admin.allowed.audience", "b")));
		assertEquals("a,b", unnamed.getProperty("auth.server.admin.allowed.audience"));
	}

	@Test
	public void audienceCheckOffOnOneSideKeepsAdminsSwitchAndTheGuardKeepsEach() {
		StandardEnvironment host = environment(Map.of("auth.server.admin.audience.claim.validate", "true"));
		StandardEnvironment pms = environment(Map.of("auth.server.admin.audience.claim.validate", "false"));

		PmsSecurityEnvironmentPostProcessor.apply(host, pms);

		// FCR1-3: admin's own login and the adapter keep admin's switch
		assertEquals("true", host.getProperty("auth.server.admin.audience.claim.validate"));
		assertNull(host.getPropertySources().get(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME)
				.getProperty("auth.server.admin.audience.claim.validate"));
		assertEquals("true", host.getProperty(PmsSecurityEnvironmentPostProcessor.ADMIN_AUDIENCE_VALIDATE));
		assertEquals("false", host.getProperty(PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE_VALIDATE));
	}

	@Test
	public void allowedUrlsStayAdminsAndServiceEndPointsAreUnions() {
		StandardEnvironment host = environment(Map.of("auth.allowed.urls", "https://admin.host/",
				"mosip.service.end-points", "/**/masterdata/**,/**/keymanager/**"));
		StandardEnvironment pms = environment(Map.of("auth.allowed.urls", "https://pmp.host/,https://admin.host/",
				"mosip.service.end-points[0]", "/**/pms/**"));

		PmsSecurityEnvironmentPostProcessor.apply(host, pms);

		// FCR1-3: only the login reads auth.allowed.urls; admin's login keeps admin's list
		assertEquals("https://admin.host/", host.getProperty("auth.allowed.urls"));
		assertNull(host.getPropertySources().get(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME)
				.getProperty("auth.allowed.urls"));
		assertEquals(List.of("/**/masterdata/**", "/**/keymanager/**", "/**/pms/**"), bind(host, "mosip.service.end-points"));
	}

	@Test
	public void noAllowedUrlsOrServiceEndPointsWritesNone() {
		StandardEnvironment host = environment(Map.of());
		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of()));
		assertNull(host.getProperty("auth.allowed.urls"));
		assertEquals(List.of(), bind(host, "mosip.service.end-points"));
	}

	@Test
	public void globalEndPointsKeepTheApplicationListAndAddPmsNoAuthPathsUnderThePartnerPrefix() {
		StandardEnvironment host = environment(Map.of("mosip.global.end-points[0]", "/**/actuator/**",
				"mosip.global.end-points[1]", "/login/**"));

		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of("pmp.api.version", "v1",
				"mosip.pms.partner.path-prefix", "/${pmp.api.version}/partnermanager")));

		assertEquals(List.of("/**/actuator/**", "/login/**", "/v1/partnermanager/actuator/**",
				"/v1/partnermanager/v3/api-docs", "/v1/partnermanager/v3/api-docs/**",
				"/v1/partnermanager/swagger-ui.html", "/v1/partnermanager/login/**", "/v1/partnermanager/csrf",
				"/v1/partnermanager/error**", "/v1/partnermanager/login-redirect/**"), bind(host, "mosip.global.end-points"));
	}

	@Test
	public void csrfOnForPmsOnlyKeepsAdminOnTheIgnoreListAndLimitsPmsHandling() {
		StandardEnvironment host = environment(Map.of("mosip.security.csrf-enable", "false",
				"mosip.kernel.csrf_ignore.url", "/x/**"));
		StandardEnvironment pms = environment(Map.of("mosip.security.csrf-enable", "true"));

		PmsSecurityEnvironmentPostProcessor.apply(host, pms);

		assertEquals("true", host.getProperty("mosip.security.csrf-enable"));
		assertEquals("/x/**,/v1/admin/**,/v1/masterdata/**", host.getProperty("mosip.kernel.csrf_ignore.url"));
		assertEquals("/v1/partnermanager,/v1/policymanager",
				host.getProperty(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY));
	}

	@Test
	public void csrfOnForAdminOnlyPutsPmsOnTheIgnoreList() {
		StandardEnvironment host = environment(Map.of("mosip.security.csrf-enable", "true"));

		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of()));

		assertEquals("true", host.getProperty("mosip.security.csrf-enable"));
		assertEquals("/v1/partnermanager/**,/v1/policymanager/**", host.getProperty("mosip.kernel.csrf_ignore.url"));
		assertNull(host.getProperty(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY));
	}

	@Test
	public void sameCsrfSwitchOnBothSidesIsLeftAlone() {
		StandardEnvironment host = environment(Map.of());
		PmsSecurityEnvironmentPostProcessor.apply(host, environment(Map.of()));
		assertNull(host.getProperty("mosip.security.csrf-enable"));
		assertNull(host.getProperty("mosip.kernel.csrf_ignore.url"));
	}

	@Test
	public void postProcessorRunsOnceAndOnlyWithPmsEnvironmentAndModuleOn() {
		PmsSecurityEnvironmentPostProcessor postProcessor = new PmsSecurityEnvironmentPostProcessor();
		assertEquals(PmsConfigEnvironmentPostProcessor.ORDER + 1, postProcessor.getOrder());

		StandardEnvironment noPms = environment(Map.of());
		postProcessor.postProcessEnvironment(noPms, null);
		assertFalse(noPms.getPropertySources().contains(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME));

		StandardEnvironment moduleOff = environment(Map.of(PmsModuleImportConfig.ENABLED_PROPERTY, "false",
				"pms.auth.server.admin.allowed.audience", "mosip-pms-client"));
		postProcessor.postProcessEnvironment(moduleOff, null);
		assertFalse(moduleOff.getPropertySources().contains(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME));

		StandardEnvironment embedded = environment(
				Map.of("pms.auth.server.admin.allowed.audience", "mosip-pms-client"));
		postProcessor.postProcessEnvironment(embedded, null);
		assertTrue(embedded.getPropertySources().contains(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME));
		assertEquals("mosip-pms-client", embedded.getProperty(PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE));

		int sources = embedded.getPropertySources().size();
		postProcessor.postProcessEnvironment(embedded, null);
		assertEquals(sources, embedded.getPropertySources().size());
	}

	private static List<String> bind(StandardEnvironment environment, String key) {
		return Binder.get(environment).bind(key, Bindable.listOf(String.class)).orElse(List.of());
	}

	private static StandardEnvironment environment(Map<String, Object> properties) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
		return environment;
	}
}
