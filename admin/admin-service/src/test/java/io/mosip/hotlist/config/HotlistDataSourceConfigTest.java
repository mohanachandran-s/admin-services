package io.mosip.hotlist.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * C4: the hotlist dialect is optional. Blank leaves the dialect to Hibernate's detection; an explicit one is
 * passed as {@code HotlistConfig} passed it. The naming strategies stay those of standalone hotlist.
 */
public class HotlistDataSourceConfigTest {

	private static final String IMPLICIT = "hibernate.implicit_naming_strategy";

	private static final String PHYSICAL = "hibernate.physical_naming_strategy";

	@Test
	public void blankDialectNotSet() {
		for (String blank : new String[] { "", "  ", null }) {
			Map<String, Object> properties = HotlistDataSourceConfig.jpaProperties(blank);
			assertFalse(properties.containsKey(HotlistDataSourceConfig.DIALECT), "dialect set for '" + blank + "'");
			assertFalse(properties.containsKey(HotlistDataSourceConfig.USE_JDBC_METADATA_DEFAULTS),
					"JDBC metadata switched off for '" + blank + "', so Hibernate could not detect the dialect");
			assertNamingStrategies(properties);
			assertFalse(properties.containsKey("hibernate.ejb.interceptor"));
			assertFalse(properties.containsKey("hibernate.session_factory.interceptor"));
		}
	}

	@Test
	public void explicitDialectPassed() {
		Map<String, Object> properties = HotlistDataSourceConfig
				.jpaProperties(" org.hibernate.dialect.PostgreSQLDialect ");
		assertEquals("org.hibernate.dialect.PostgreSQLDialect", properties.get(HotlistDataSourceConfig.DIALECT));
		assertEquals(Boolean.FALSE, properties.get(HotlistDataSourceConfig.USE_JDBC_METADATA_DEFAULTS));
		assertNamingStrategies(properties);
		assertFalse(properties.containsKey("hibernate.ejb.interceptor"));
		assertEquals(4, properties.size());
	}

	private static void assertNamingStrategies(Map<String, Object> properties) {
		assertEquals("org.springframework.boot.hibernate.SpringImplicitNamingStrategy", properties.get(IMPLICIT));
		assertEquals("org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy", properties.get(PHYSICAL));
	}
}
