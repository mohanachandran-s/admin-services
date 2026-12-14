package io.mosip.mergedtest.pms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.admin.bulkdataupload.service.impl.BulkDataUploadServiceImpl;
import io.mosip.mergedadmin.web.ModuleActuatorAliasFilter;
import io.mosip.pms.config.PmsCodeEnvironment;
import io.mosip.pms.config.PmsConfigEnvironmentPostProcessor;
import io.mosip.pms.config.PmsInjectionConfig;
import io.mosip.pms.config.PmsJacksonConfig;
import io.mosip.pms.partner.response.dto.PartnerCertificateResponseDto;
import io.mosip.pms.partner.service.impl.PartnerServiceImpl;
import io.mosip.pms.policy.service.PolicyManagementService;

/**
 * b20_fix_round A, B and C in the whole admin-service application with PMS embedded (the application of
 * {@link FullApplicationContextWithPmsTest}): the application environment has admin's test configuration
 * ({@code mosip.kernel.xsdstorage-uri=LOCAL}, {@code mosip.optional-languages=ara,fra,tam}), PMS the local stack's
 * configuration ({@link FullApplicationContextWithPmsTest#addLocalStackConfig}).
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true" })
@ContextConfiguration(initializers = PmsOwnConfigurationMergedContextTest.LocalStackPmsConfigInitializer.class)
public class PmsOwnConfigurationMergedContextTest {

	/**
	 * Plays the config server as {@code FullApplicationContextWithPmsTest.PmsTestConfigInitializer} does, without the
	 * local values of the stack.
	 */
	public static class LocalStackPmsConfigInitializer
			implements ApplicationContextInitializer<ConfigurableApplicationContext> {

		@Override
		public void initialize(ConfigurableApplicationContext context) {
			Map<String, Object> settings = missingPmsKeys();
			settings.put("javax.persistence.jdbc.driver", "org.h2.Driver");
			settings.put("javax.persistence.jdbc.url",
					"jdbc:h2:mem:pmsownconfig;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;INIT=CREATE SCHEMA IF NOT EXISTS \"pms\"");
			settings.put("javax.persistence.jdbc.user", "sa");
			settings.put("javax.persistence.jdbc.password", "");
			settings.put("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
			settings.put("hibernate.show_sql", "false");
			FullApplicationContextWithPmsTest.addLocalStackConfig(context.getEnvironment(), settings);
		}

		static Map<String, Object> missingPmsKeys() {
			Map<String, Object> keys = new LinkedHashMap<>();
			String keycloak = "http://localhost:8080";
			keys.put("mosip.iam.open-id-url", keycloak + "/auth/realms/{realmId}/protocol/openid-connect/");
			keys.put("mosip.iam.realm.operations.base-url", keycloak + "/auth/admin/realms/{realmId}");
			keys.put("mosip.iam.admin-url", keycloak + "/auth/admin/");
			keys.put("mosip.iam.admin-realm-id", "admin");
			keys.put("mosip.iam.roles-extn-url", "realms/mosip/roles");
			keys.put("mosip.iam.users-extn-url", "realms/mosip/users");
			keys.put("mosip.iam.role-user-mapping-url", "/{userId}/role-mappings/realm");
			keys.put("spring_config_url_env", "http://localhost:51000/config");
			keys.put("active_profile_env", "default");
			keys.put("spring_config_label_env", "master");
			// the local-only keys the removed pms/local-dev-setup copy appended (test-only values)
			keys.put("keycloak.internal.url", "http://localhost:8090");
			keys.put("keycloak.external.url", "http://localhost:8090");
			keys.put("mosip.api.internal.host", "localhost");
			keys.put("mosip.api.public.host", "localhost");
			keys.put("db.dbuser.password", "local-dummy-dbuser");
			keys.put("mosip.pms.client.secret", "local-dummy-pms-client-secret");
			keys.put("keycloak.admin.password", "local-dummy-keycloak-admin");
			return keys;
		}
	}

	private static final String TIMESTAMP_FROM_KEYMANAGER = "2026-12-10T08:26:49.227813713";

	@MockitoBean
	private io.mosip.admin.packetstatusupdater.util.AuditUtil adminAuditUtil;

	@MockitoBean
	private io.mosip.masterdata.utils.AuditUtil masterdataAuditUtil;

	@Autowired
	private ConfigurableApplicationContext context;

	@Autowired
	private ObjectMapper primaryObjectMapper;

	@Autowired
	@Qualifier("masterdataActuatorAliasFilter")
	private FilterRegistrationBean<ModuleActuatorAliasFilter> masterdataAliasFilter;

	/** A: PMS_POL_051 came from {@code pmp.auth.policy.schema} resolving against admin's xsdstorage-uri. */
	@Test
	public void policySchemaResolvesFromPmsConfigNotAdmins() {
		ConfigurableEnvironment host = context.getEnvironment();
		assertEquals("LOCAL", host.getProperty("mosip.kernel.xsdstorage-uri"));
		Environment pmsEnvironment = (Environment) field(target(PolicyManagementService.class), "environment");
		assertTrue(pmsEnvironment instanceof PmsCodeEnvironment);
		String schema = pmsEnvironment.getProperty("pmp.auth.policy.schema");
		assertNotNull(schema);
		assertFalse(schema, schema.startsWith("LOCAL"));
		assertEquals(pmsEnvironment.getProperty("mosip.kernel.xsdstorage-uri") + "auth-policy-schema.json", schema);
		assertTrue(schema, schema.endsWith("/partner-management/test/master/auth-policy-schema.json"));
	}

	/** A: {@code @Value} in PMS code takes PMS's value; the same key in admin code keeps admin's. */
	@Test
	public void valueInjectionIsPmsFirstForPmsCodeOnly() {
		assertEquals("ara,fra", field(target(PartnerServiceImpl.class), "optionalLanguges"));
		assertEquals("ara,fra,tam", field(target(BulkDataUploadServiceImpl.class), "optionalLanguages"));
		assertEquals("ara,fra,tam", context.getEnvironment().getProperty("mosip.optional-languages"));
	}

	/** A: each of the 25 keys PMS must have under its own prefix reads PMS's value in PMS code. */
	@Test
	public void conflictingKeysReadPmsValuesInPmsCode() {
		PmsCodeEnvironment pmsCode = (PmsCodeEnvironment) field(target(PartnerServiceImpl.class), "environment");
		int checked = 0;
		for (String key : PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS) {
			String pmsValue = rawValue(PmsCodeEnvironment.PREFIX + key);
			assertNotNull(key, pmsValue);
			assertEquals(key, pmsCode.resolveRequiredPlaceholders(pmsValue), pmsCode.getProperty(key));
			checked++;
		}
		assertEquals(25, checked);
	}

	/** The text of a setting in the application environment, its placeholders not resolved. */
	private String rawValue(String key) {
		for (PropertySource<?> source : context.getEnvironment().getPropertySources()) {
			Object value = source.getProperty(key);
			if (value != null) {
				return value.toString();
			}
		}
		return null;
	}

	/** A and B: every PMS bean's Environment is the PMS one and every unqualified ObjectMapper is PMS's. */
	@Test
	public void everyPmsBeanGetsPmsEnvironmentAndMapperAndAdminBeansKeepTheirs() {
		Object pmsMapper = context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER);
		assertNotSame(primaryObjectMapper, pmsMapper);
		List<String> pmsInjections = new ArrayList<>();
		List<String> adminInjections = new ArrayList<>();
		for (String name : context.getBeanDefinitionNames()) {
			Object bean = context.getBeanFactory().getSingleton(name);
			if (bean == null || Mockito.mockingDetails(bean).isMock()) {
				continue;
			}
			Object target = AopTestUtils.getUltimateTargetObject(bean);
			Class<?> type = AopUtils.getTargetClass(target);
			boolean pms = PmsInjectionConfig.isPmsCode(type);
			boolean admin = type.getName().startsWith("io.mosip.admin.")
					|| type.getName().startsWith("io.mosip.masterdata.");
			ReflectionUtils.doWithFields(type, field -> {
				if (!field.isAnnotationPresent(Autowired.class) || field.isAnnotationPresent(Qualifier.class)) {
					return;
				}
				ReflectionUtils.makeAccessible(field);
				Object value = field.get(target);
				if (pms && ObjectMapper.class.equals(field.getType())) {
					assertSame(type.getName() + "." + field.getName(), pmsMapper, value);
					pmsInjections.add(field.toString());
				} else if (pms && Environment.class.equals(field.getType())) {
					assertTrue(type.getName() + "." + field.getName(), value instanceof PmsCodeEnvironment);
					pmsInjections.add(field.toString());
				} else if (admin && ObjectMapper.class.equals(field.getType())) {
					assertSame(type.getName() + "." + field.getName(), primaryObjectMapper, value);
					adminInjections.add(field.toString());
				} else if (admin && Environment.class.equals(field.getType())) {
					assertSame(type.getName() + "." + field.getName(), context.getEnvironment(), value);
					adminInjections.add(field.toString());
				}
			});
		}
		assertTrue(pmsInjections.toString(), pmsInjections.size() >= 15);
		assertFalse(adminInjections.isEmpty());
	}

	/** B: keymanager's nanosecond timestamp, which admin's mapper rejects at index 23, parses as in standalone PMS. */
	@Test
	public void keymanagerNanosecondTimestampParsesWithThePmsMapper() throws Exception {
		ObjectMapper mapper = (ObjectMapper) field(target(PartnerServiceImpl.class), "mapper");
		String json = "{\"certificateId\":\"c1\",\"signedCertificateData\":\"d\",\"timestamp\":\""
				+ TIMESTAMP_FROM_KEYMANAGER + "\"}";
		PartnerCertificateResponseDto response = mapper.readValue(json, PartnerCertificateResponseDto.class);
		assertEquals(LocalDateTime.of(2026, 12, 10, 8, 26, 49, 227813713), response.getTimestamp());
		assertEquals("c1", response.getCertificateId());
		// admin's shared mapper is unchanged (its fixed pattern)
		assertThrows(Exception.class, () -> primaryObjectMapper.readValue(json, PartnerCertificateResponseDto.class));
	}

	/** C: {@code /v1/masterdata/actuator/health} answers from admin's actuator (base: 500 KER-MSD-500). */
	@Test
	public void masterdataHealthAnswersFromAdminsActuator() throws Exception {
		MockMvc withAlias = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
				.addFilters(masterdataAliasFilter.getFilter()).build();
		MockMvc withoutAlias = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
		withAlias.perform(get("/v1/masterdata/actuator/health")).andExpect(forwardedUrl("/v1/admin/actuator/health"));
		withoutAlias.perform(get("/v1/admin/actuator/health")).andExpect(status().isOk());
		withAlias.perform(get("/v1/masterdata/actuator/health/liveness"))
				.andExpect(forwardedUrl("/v1/admin/actuator/health/liveness"));
		withoutAlias.perform(get("/v1/masterdata/actuator/health")).andExpect(status().isInternalServerError());
		for (String path : List.of("/v1/masterdata/swagger-ui.html", "/v1/masterdata/v3/api-docs",
				"/v1/masterdata/actuator/env")) {
			MvcResult result = withAlias.perform(get(path)).andReturn();
			assertNull(path, result.getResponse().getForwardedUrl());
		}
		int securityFilterOrder = context.getEnvironment().getProperty("spring.security.filter.order", Integer.class,
				-100);
		assertEquals(securityFilterOrder - 1, masterdataAliasFilter.getOrder());
	}

	private Object target(Class<?> type) {
		return AopTestUtils.getUltimateTargetObject(context.getBean(type));
	}

	private static Object field(Object target, String name) {
		Field field = ReflectionUtils.findField(target.getClass(), name);
		assertNotNull(name, field);
		ReflectionUtils.makeAccessible(field);
		return ReflectionUtils.getField(field, target);
	}
}
