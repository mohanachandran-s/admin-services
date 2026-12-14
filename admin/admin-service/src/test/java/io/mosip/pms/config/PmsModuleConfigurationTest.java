/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.Test;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;

import io.mosip.pms.common.helper.FilterHelper;
import io.mosip.pms.common.helper.SearchHelper;
import io.mosip.pms.common.helper.WebSubPublisher;
import io.mosip.pms.common.util.PageUtils;
import io.mosip.pms.common.util.RestUtil;
import io.mosip.pms.common.validator.FilterColumnValidator;
import io.mosip.pms.service.PartnerManagementService;

/**
 * Unit tests of {@link PmsModuleConfiguration} (PMS-INTO-ADMIN batch 3): the
 * standalone application keeps the same scan and imports through it, and the
 * keys moved from {@code bootstrap.properties} resolve once, from the partner
 * management section of {@code application.properties}.
 */
public class PmsModuleConfigurationTest {

	/** Key groups moved out of bootstrap.properties, with the number of keys in each. */
	private static final Map<String, Integer> MOVED_GROUPS = Map.ofEntries(
			Map.entry("mosip.role.pms.", 44),
			Map.entry("mosip.pms.api.id.", 60),
			Map.entry("spring.batch.", 6),
			Map.entry("mosip.pms.batch.job.", 20),
			Map.entry("email.notification.", 16),
			Map.entry("mosip.iam.role-users-url", 1),
			// fix2: the PMS application keys a host would otherwise lose (lib jar excludes bootstrap*.properties)
			Map.entry("pmp.", 7),
			Map.entry("openapi.partnerManagementService.", 4),
			Map.entry("openapi.policyManagementService.", 4),
			Map.entry("mosip.service.keymanager.crypto.", 2),
			Map.entry("mosip.pmp.host", 1),
			// mosip.kernel.keymanager.url: no fallback here any more, application-default.properties always sets it
			Map.entry("mosip.pms.partner.path-prefix", 1),
			Map.entry("mosip.pms.policy.path-prefix", 1));

	private static final int MOVED_KEY_COUNT = 192;

	/** Heading of the moved keys in the main {@code application.properties}. */
	private static final String SECTION = "# ==================== Partner management";

	/** Keys of that section PMS reads before the plain key, which admin keeps. */
	private static final Set<String> PREFIXED_KEYS = Set.of("pms.spring.application.name", "pms.auth.jwt.expiry");

	/** Keys the host also sets (same value): admin starts no batch job at startup either. */
	private static final Set<String> HOST_AND_MODULE_KEYS = Set.of("spring.batch.job.enabled");

	@Test
	public void standaloneApplicationImportsModuleConfiguration() {
		Import imports = PartnerManagementService.class.getAnnotation(Import.class);
		assertNotNull(imports);
		assertArrayEquals(new Class<?>[] { PmsModuleConfiguration.class }, imports.value());
	}

	@Test
	public void standaloneScanEqualsModuleScan() {
		ComponentScan standalone = PartnerManagementService.class.getAnnotation(ComponentScan.class);
		ComponentScan module = PmsModuleConfiguration.class.getAnnotation(ComponentScan.class);
		assertArrayEquals(module.basePackages(), standalone.basePackages());
		assertEquals(Arrays.toString(module.excludeFilters()), Arrays.toString(standalone.excludeFilters()));
	}

	@Test
	public void moduleConfigurationCarriesTheMovedScanAndImports() {
		Import imports = PmsModuleConfiguration.class.getAnnotation(Import.class);
		assertEquals(Set.of(WebSubPublisher.class, RestUtil.class, FilterColumnValidator.class, FilterHelper.class,
				SearchHelper.class, PageUtils.class), new HashSet<>(Arrays.asList(imports.value())));

		ComponentScan scan = PmsModuleConfiguration.class.getAnnotation(ComponentScan.class);
		assertArrayEquals(new String[] { "io.mosip.pms.*", "io.mosip.kernel.websub.api.config",
				"io.mosip.kernel.templatemanager.velocity.builder", "${mosip.auth.adapter.impl.basepackage}",
				"io.mosip.kernel.authcodeflowproxy.*" }, scan.basePackages());
		assertEquals(2, scan.excludeFilters().length);
	}

	@Test
	public void moduleConfigurationIsNotAComponentScanCandidate() {
		assertFalse("a scan of io.mosip.pms.* must not pick up the module wiring",
				AnnotatedElementUtils.hasAnnotation(PmsModuleConfiguration.class, Component.class));
	}

	@Test
	public void movedKeysAreInApplicationPropertiesOnly() throws IOException {
		assertFalse("bootstrap.properties is back", mainResource("bootstrap.properties").exists());
		assertFalse("pms-module.properties is back", mainResource("pms-module.properties").exists());
		assertNull("the module declares no property file of its own",
				PmsModuleConfiguration.class.getAnnotation(PropertySource.class));
		assertNull(PmsApiPathConfig.class.getAnnotation(PropertySource.class));

		Properties section = section(SECTION, "");
		assertEquals(PREFIXED_KEYS, section.stringPropertyNames().stream()
				.filter(key -> key.startsWith(PmsCodeEnvironment.PREFIX)).collect(Collectors.toSet()));
		Properties admin = section("", SECTION);
		assertTrue("keys admin sets too", admin.stringPropertyNames().containsAll(HOST_AND_MODULE_KEYS));
		Set<String> twice = new HashSet<>(section.stringPropertyNames());
		twice.retainAll(admin.stringPropertyNames());
		assertEquals("keys in both sections", Set.of(), twice);

		Properties module = moduleProperties();
		for (Map.Entry<String, Integer> group : MOVED_GROUPS.entrySet()) {
			assertEquals(group.getKey(), group.getValue().longValue(), count(module, group.getKey()));
		}
		assertEquals(MOVED_KEY_COUNT, module.stringPropertyNames().size());
	}

	@Test
	public void movedKeysResolveFromApplicationProperties() throws IOException {
		StandardEnvironment environment = moduleEnvironment();
		environment.getPropertySources()
				.addLast(new MapPropertySource("host", Map.of("keycloak.external.url", "https://iam.example",
						"mosip.api.internal.url", "https://api-internal.example", "mosipbox.public.url", "https://api.example",
						"mosip.kernel.keymanager.url", "https://keymanager.example")));

		for (String key : moduleProperties().stringPropertyNames()) {
			assertNotNull(key, environment.getRequiredProperty(key));
		}
		assertEquals("PARTNER_ADMIN,POLICYMANAGER", environment.getProperty("mosip.role.pms.getallpolicies"));
		assertEquals("mosip.pms.policies.get", environment.getProperty("mosip.pms.api.id.policies.get"));
		assertEquals("false", environment.getProperty("spring.batch.job.enabled"));
		assertEquals("https://iam.example/auth/admin/realms/mosip/roles/{userRole}/users?max=-1",
				environment.getProperty("mosip.iam.role-users-url"));
	}

	@Test
	public void higherPrecedenceSourcesStillOverrideModuleDefaults() throws IOException {
		StandardEnvironment environment = moduleEnvironment();
		environment.getPropertySources()
				.addFirst(new MapPropertySource("configServer", Map.of("mosip.role.pms.getallpolicies", "ROLE_X")));

		assertEquals("ROLE_X", environment.getProperty("mosip.role.pms.getallpolicies"));
	}

	private static StandardEnvironment moduleEnvironment() throws IOException {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addLast(new PropertiesPropertySource("module", moduleProperties()));
		return environment;
	}

	/** The 192 moved keys: the partner management section, and those admin sets too. */
	static Properties moduleProperties() throws IOException {
		Properties module = section(SECTION, "");
		PREFIXED_KEYS.forEach(module::remove);
		Properties admin = section("", SECTION);
		HOST_AND_MODULE_KEYS.forEach(key -> module.setProperty(key, admin.getProperty(key)));
		return module;
	}

	/** The main application.properties from the first {@code from} up to the next {@code to} (empty: the end). */
	private static Properties section(String from, String to) throws IOException {
		String text = mainResource("application.properties").getContentAsString(StandardCharsets.ISO_8859_1);
		int start = text.indexOf(from);
		assertTrue(from, start >= 0);
		Properties properties = new Properties();
		properties.load(new StringReader(to.isEmpty() ? text.substring(start) : text.substring(start, text.indexOf(to))));
		return properties;
	}

	/** A resource of the main classes: the test classpath has files of the same names. */
	private static Resource mainResource(String name) throws IOException {
		return new UrlResource(PmsModuleConfiguration.class.getProtectionDomain().getCodeSource().getLocation())
				.createRelative(name);
	}

	private static long count(Properties properties, String prefix) {
		return properties.stringPropertyNames().stream().filter(key -> key.startsWith(prefix)).count();
	}
}
