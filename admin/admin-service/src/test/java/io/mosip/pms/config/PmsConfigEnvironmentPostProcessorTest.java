/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

import com.zaxxer.hikari.HikariDataSource;

/**
 * The one configuration of admin-service as PMS reads it (CONFIG_DESIGN sections 2, 3 and 5):
 * {@link PmsConfigEnvironmentPostProcessor} stops the start when a required {@code pms.} setting is missing,
 * {@link PmsCodeEnvironment} reads {@code pms.<key>} before {@code <key>}, and the application environment never
 * sees a prefixed value under its plain name.
 */
public class PmsConfigEnvironmentPostProcessorTest {

	private static final String JDBC_URL = "javax.persistence.jdbc.url";

	private static final String ADMIN_URL = "jdbc:postgresql://db:5432/mosip_master";

	private static final String PMS_URL = "jdbc:postgresql://db:5432/mosip_pms";

	private static final String HIBERNATE_DIALECT = "hibernate.dialect";

	private static final String H2_DIALECT = "org.hibernate.dialect.H2Dialect";

	private static final String HBM2DDL = "hibernate.hbm2ddl.auto";

	private static final String ORDERED = "mosip.pms.precedence";

	private static final String MARKER = "value-that-must-not-be-printed";

	// --- the startup check ---

	@Test
	public void oneMissingSettingStopsTheStartAndIsNamed() {
		Map<String, Object> settings = requiredSettings();
		settings.remove("pms." + JDBC_URL);
		// admin's value under the plain name does not count
		settings.put(JDBC_URL, ADMIN_URL);
		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> check(settings));
		assertEquals("Partner management settings are missing from admin-default.properties: pms." + JDBC_URL
				+ ". partner-management-default.properties is no longer read; see the release notes.",
				failure.getMessage());
	}

	@Test
	public void everyMissingSettingIsNamed() {
		// an unreachable optional config server looks like this too
		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> check(new LinkedHashMap<>()));
		for (String key : PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS) {
			assertTrue(key, failure.getMessage().contains(" pms." + key));
		}
	}

	@Test
	public void moduleOffChecksNothing() {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put(PmsModuleImportConfig.ENABLED_PROPERTY, "false");
		check(settings);
		settings.put(PmsModuleImportConfig.ENABLED_PROPERTY, "true");
		assertThrows(IllegalStateException.class, () -> check(settings));
	}

	@Test
	public void unresolvedPlaceholderCountsAsPresent() {
		Map<String, Object> settings = requiredSettings();
		settings.put("pms.mosip.iam.module.clientID", "${defined.nowhere}");
		StandardEnvironment environment = check(settings);
		assertTrue(environment.containsProperty("pms.mosip.iam.module.clientID"));
	}

	@Test
	public void messageHasNoValue() {
		Map<String, Object> settings = requiredSettings();
		settings.remove("pms.mosip.kernel.xsdstorage-uri");
		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> check(settings));
		assertFalse(failure.getMessage(), failure.getMessage().contains(MARKER));
		assertFalse(failure.getMessage(), failure.getMessage().contains(JDBC_URL));
	}

	// --- the order PMS reads in ---

	@Test
	public void prefixedConfigWinsOverEveryPlainSource() {
		StandardEnvironment host = orderedHost(Map.of("pms." + ORDERED, "pms-config"));
		assertEquals("pms-config", PmsCodeEnvironment.of(host).getProperty(ORDERED));
		assertEquals("cmdline", host.getProperty(ORDERED));
	}

	@Test
	public void prefixedSystemPropertyWinsOverPrefixedConfig() {
		StandardEnvironment host = orderedHost(Map.of("pms." + ORDERED, "pms-config"));
		host.getPropertySources().replace("systemProperties",
				new MapPropertySource("systemProperties", Map.of("pms." + ORDERED, "pms-sysprop", ORDERED, "sysprop")));
		assertEquals("pms-sysprop", PmsCodeEnvironment.of(host).getProperty(ORDERED));
	}

	@Test
	public void prefixedEnvironmentVariableWinsOverPrefixedConfig() {
		StandardEnvironment host = orderedHost(Map.of("pms." + ORDERED, "pms-config"));
		host.getPropertySources().replace("systemEnvironment", new SystemEnvironmentPropertySource("systemEnvironment",
				Map.of("PMS_MOSIP_PMS_PRECEDENCE", "pms-sysenv", "MOSIP_PMS_PRECEDENCE", "sysenv")));
		assertEquals("pms-sysenv", PmsCodeEnvironment.of(host).getProperty(ORDERED));
	}

	@Test
	public void plainSystemPropertyAndEnvironmentWinOverPlainConfig() {
		StandardEnvironment host = orderedHost(Map.of("pms.other", "x"));
		assertEquals("cmdline", PmsCodeEnvironment.of(host).getProperty(ORDERED));
		host.getPropertySources().remove("commandLineArgs");
		assertEquals("sysprop", PmsCodeEnvironment.of(host).getProperty(ORDERED));
		host.getPropertySources().remove("systemProperties");
		assertEquals("sysenv", PmsCodeEnvironment.of(host).getProperty(ORDERED));
	}

	@Test
	public void plainConfigWinsOverTheJarsDefaults() {
		StandardEnvironment host = orderedHost(Map.of("pms.other", "x"));
		for (String name : new String[] { "commandLineArgs", "systemProperties", "systemEnvironment" }) {
			host.getPropertySources().remove(name);
		}
		assertEquals("config", PmsCodeEnvironment.of(host).getProperty(ORDERED));
		host.getPropertySources().remove("config");
		assertEquals("jar", PmsCodeEnvironment.of(host).getProperty(ORDERED));
	}

	@Test
	public void placeholdersFollowTheSameOrderAtEveryLevel() {
		PmsCodeEnvironment pms = PmsCodeEnvironment.of(orderedHost(Map.of("outer", "${middle}/o", "middle",
				"${" + ORDERED + "}/m", "pms." + ORDERED, "${only.base}", "only.base", "admin-base", "pms.only.base",
				"pms-base")));
		assertEquals("pms-base/m/o", pms.getProperty("outer"));
		assertEquals("x pms-base/m/o", pms.resolveRequiredPlaceholders("x ${outer}"));
	}

	// --- isolation ---

	@Test
	public void pmsReadsItsOwnValueAndAdminKeepsIts() {
		StandardEnvironment host = host();
		PropertyResolver pms = PmsPropertyResolver.select(host);
		assertNotSame(host, pms);
		assertEquals(PMS_URL, pms.getProperty(JDBC_URL));
		assertEquals(Integer.valueOf(7), pms.getProperty("hikari.maximumPoolSize", Integer.class));
		assertEquals(ADMIN_URL, host.getProperty(JDBC_URL));
		assertNull(host.getProperty("hikari.maximumPoolSize"));
		assertEquals("shared", pms.getProperty("mosip.shared"));
		assertEquals("shared", host.getProperty("mosip.shared"));
	}

	@Test
	public void prefixedSettingsDoNotResolveInTheHostEnvironmentAndBinder() {
		StandardEnvironment host = host();
		ConfigurationPropertySources.attach(host);
		Binder binder = Binder.get(host);
		PropertyResolver pms = PmsPropertyResolver.select(host);
		for (String key : new String[] { "javax.persistence.jdbc.schema", "hikari.maximumPoolSize",
				"mosip.iam.adapter.appid", "mosip.iam.module.clientID" }) {
			assertTrue(key, pms.containsProperty(key));
			assertNull(key + " leaked into the host environment", host.getProperty(key));
			ConfigurationPropertyName name = ConfigurationPropertyName.adapt(key, '.');
			assertFalse(key + " leaked into the host Binder", binder.bind(name, Bindable.of(String.class)).isBound());
			for (ConfigurationPropertySource source : ConfigurationPropertySources.get(host)) {
				assertNull(key + " leaked through " + source, source.getConfigurationProperty(name));
			}
		}
		assertEquals(ADMIN_URL, binder.bind(JDBC_URL, String.class).get());
	}

	/**
	 * Boot replaces a property source whose {@code source} is an environment by that environment's own sources: the
	 * prefix source must hold something else, or PMS binds admin's values.
	 */
	@Test
	public void bindingThroughThePmsViewGivesThePmsValue() {
		PmsCodeEnvironment pms = PmsCodeEnvironment.of(host());
		PropertySource<?> prefixed = pms.getPropertySources().get(PmsCodeEnvironment.PREFIX_SOURCE);
		assertFalse(prefixed.getSource() instanceof ConfigurableEnvironment);
		assertEquals(PMS_URL, Binder.get(pms).bind(JDBC_URL, String.class).get());
		assertEquals("shared", Binder.get(pms).bind("mosip.shared", String.class).get());
	}

	@Test
	public void relaxedNamesGiveThePmsValue() {
		StandardEnvironment host = host();
		host.getPropertySources().addFirst(new MapPropertySource("adminLogin",
				Map.of("mosip.iam.module.clientID", "mosip-admin-client")));
		assertEquals("mosip-pms-client", PmsCodeEnvironment.of(host).getProperty("mosip.iam.module.clientid"));
		assertEquals("mosip-pms-client", PmsCodeEnvironment.of(host).getProperty("mosip.iam.module.clientID"));
	}

	@Test
	public void requiredSettingsCoverTheDesign() {
		assertEquals(25, PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.size());
		assertEquals(25, PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.stream().distinct().count());
		assertTrue(PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.contains("mosip.kernel.xsdstorage-uri"));
		// security review F4: an admin-only value of the audience switch must not reach PMS
		assertTrue(PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.contains("auth.server.admin.audience.claim.validate"));
		// optional in PMS itself
		assertFalse(PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.contains("javax.persistence.jdbc.schema"));
		assertTrue(PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.stream()
				.noneMatch(key -> key.startsWith(PmsCodeEnvironment.PREFIX)));
	}

	@Test
	public void checkLeavesTheEnvironmentAsItIs() {
		StandardEnvironment environment = environment(requiredSettings());
		int sources = environment.getPropertySources().size();
		PmsConfigEnvironmentPostProcessor postProcessor = new PmsConfigEnvironmentPostProcessor();
		postProcessor.postProcessEnvironment(environment, null);
		postProcessor.postProcessEnvironment(environment, null);
		assertEquals(sources, environment.getPropertySources().size());
		assertEquals(PmsConfigEnvironmentPostProcessor.ORDER, postProcessor.getOrder());
	}

	@Test
	public void resolverFallsBackToHostWithoutPrefixedSettings() {
		MockEnvironment withoutPrefix = new MockEnvironment().withProperty(JDBC_URL, ADMIN_URL);
		assertNull(PmsCodeEnvironment.of(withoutPrefix));
		PmsPropertyResolver resolver = new PmsPropertyResolver(withoutPrefix);
		assertSame(withoutPrefix, resolver.getPropertyResolver());
		assertEquals(ADMIN_URL, resolver.getProperty(JDBC_URL));
		assertTrue(resolver.containsProperty(JDBC_URL));
		assertEquals(Integer.valueOf(25), resolver.getProperty("hikari.maximumPoolSize", Integer.class, 25));
	}

	@Test
	public void embeddedDataSourceReadsThePrefixedSettings() {
		// the admin values would fail: the MySQL5 dialect is not on the classpath
		dataSourceRunner().withPropertyValues("javax.persistence.jdbc.driver=org.h2.Driver",
				JDBC_URL + "=jdbc:h2:mem:pmsb10admin", "javax.persistence.jdbc.user=sa", "hikari.maximumPoolSize=11",
				HIBERNATE_DIALECT + "=org.hibernate.dialect.MySQL5Dialect", "pms." + JDBC_URL + "=jdbc:h2:mem:pmsb10pms",
				"pms.javax.persistence.jdbc.user=sa", "pms.hikari.maximumPoolSize=3",
				"pms.javax.persistence.jdbc.schema=PUBLIC", "pms." + HIBERNATE_DIALECT + "=" + H2_DIALECT,
				"pms." + HBM2DDL + "=none").run(context -> {
					HikariDataSource dataSource = (HikariDataSource) context.getBean("pmsDataSource", DataSource.class);
					try {
						assertEquals("jdbc:h2:mem:pmsb10pms", dataSource.getJdbcUrl());
						assertEquals(3, dataSource.getMaximumPoolSize());
						assertEquals("PUBLIC", dataSource.getSchema());
					} finally {
						dataSource.close();
					}
				});
	}

	@Test
	public void standaloneDataSourceReadsApplicationEnvironment() {
		dataSourceRunner().withPropertyValues("javax.persistence.jdbc.driver=org.h2.Driver",
				JDBC_URL + "=jdbc:h2:mem:pmsb10standalone", "javax.persistence.jdbc.user=sa",
				"hikari.maximumPoolSize=11", HIBERNATE_DIALECT + "=" + H2_DIALECT, HBM2DDL + "=none").run(context -> {
					HikariDataSource dataSource = (HikariDataSource) context.getBean("pmsDataSource", DataSource.class);
					try {
						assertEquals("jdbc:h2:mem:pmsb10standalone", dataSource.getJdbcUrl());
						assertEquals(11, dataSource.getMaximumPoolSize());
						assertEquals(3000, dataSource.getValidationTimeout());
						assertEquals(60000, dataSource.getConnectionTimeout());
						assertEquals(200000, dataSource.getIdleTimeout());
						assertEquals(0, dataSource.getMinimumIdle());
					} finally {
						dataSource.close();
					}
				});
	}

	private static ApplicationContextRunner dataSourceRunner() {
		return new ApplicationContextRunner().withBean(LazyInitializationBeanFactoryPostProcessor.class)
				.withUserConfiguration(PartnerManagerDataSourceConfig.class);
	}

	/** An application environment with one setting in every kind of source, and {@code config} in the config server's. */
	private static StandardEnvironment orderedHost(Map<String, Object> config) {
		StandardEnvironment host = new StandardEnvironment();
		MutablePropertySources sources = host.getPropertySources();
		sources.replace("systemProperties", new MapPropertySource("systemProperties", Map.of(ORDERED, "sysprop")));
		sources.replace("systemEnvironment", new SystemEnvironmentPropertySource("systemEnvironment",
				Map.of("MOSIP_PMS_PRECEDENCE", "sysenv")));
		sources.addFirst(new SimpleCommandLinePropertySource("--" + ORDERED + "=cmdline"));
		Map<String, Object> settings = new LinkedHashMap<>(config);
		settings.put(ORDERED, "config");
		sources.addLast(new MapPropertySource("config", settings));
		sources.addLast(new MapPropertySource("jar", Map.of(ORDERED, "jar", "pms.jar.only", "x")));
		return host;
	}

	/** An application environment with admin's settings and PMS's prefixed ones. */
	private static StandardEnvironment host() {
		return environment(Map.of(JDBC_URL, ADMIN_URL, "mosip.shared", "shared", "pms." + JDBC_URL, PMS_URL,
				"pms.javax.persistence.jdbc.schema", "pms", "pms.hikari.maximumPoolSize", "7",
				"pms.mosip.iam.adapter.appid", "partner", "pms.mosip.iam.module.clientID", "mosip-pms-client"));
	}

	private static Map<String, Object> requiredSettings() {
		Map<String, Object> settings = new LinkedHashMap<>();
		PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.forEach(key -> settings.put("pms." + key, MARKER));
		return settings;
	}

	private static StandardEnvironment environment(Map<String, Object> settings) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addLast(new MapPropertySource("config", settings));
		return environment;
	}

	private static StandardEnvironment check(Map<String, Object> settings) {
		StandardEnvironment environment = environment(settings);
		new PmsConfigEnvironmentPostProcessor().postProcessEnvironment(environment, null);
		return environment;
	}
}
