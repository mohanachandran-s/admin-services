package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.DependencyDescriptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.util.ReflectionUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.admin.bulkdataupload.service.impl.BulkDataUploadServiceImpl;
import io.mosip.admin.config.ResponseBodyAdviceConfig;
import io.mosip.admin.packetstatusupdater.service.impl.PacketStatusUpdateServiceImpl;
import io.mosip.pms.config.PmsInjectionConfig.PmsAutowireCandidateResolver;
import io.mosip.pms.partner.service.impl.PartnerServiceImpl;

/**
 * b20_fix_round A and B: PMS code reads PMS's own configuration (placeholders inside the values included) and
 * PMS's own ObjectMapper; admin code and the merged-only PMS wiring read admin's. The application environment
 * here carries admin's value of every one of the 24 {@link PmsConfigEnvironmentPostProcessor#REQUIRED_KEYS} under
 * its plain name and PMS's under the prefix {@code pms.} (among them {@code mosip.kernel.xsdstorage-uri}, the cause
 * of PMS_POL_051).
 */
public class PmsInjectionConfigTest {

	private static final String XSD_STORAGE_URI = "mosip.kernel.xsdstorage-uri";

	private static final String AUTH_POLICY_SCHEMA = "pmp.auth.policy.schema";

	private static final String CONFIG_SERVER = "http://config-server/config";

	/** What standalone PMS resolves {@code mosip.kernel.xsdstorage-uri} to (application-default). */
	private static final String PMS_XSD_STORAGE_URI = CONFIG_SERVER + "/partner-management/default/master/";

	private ConfigurableEnvironment host;

	private PmsCodeEnvironment pmsCode;

	@Before
	public void setUp() {
		host = new StandardEnvironment();
		Map<String, Object> hostApplication = new LinkedHashMap<>();
		hostApplication.put("spring.application.name", "admin-service");
		hostApplication.put("spring.cloud.config.uri", CONFIG_SERVER);
		hostApplication.put("spring.cloud.config.label", "master");
		hostApplication.put("spring.profiles.active", "default");
		hostApplication.put("mosip.optional-languages", "ara,fra,tam");
		hostApplication.put("only.in.admin", "admin-only");
		hostApplication.put("pms.spring.application.name", "partner-management");
		Map<String, Object> adminDefault = new LinkedHashMap<>();
		for (String key : PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS) {
			adminDefault.put(key, "admin:" + key);
			adminDefault.put("pms." + key, "pms:" + key);
		}
		adminDefault.put(XSD_STORAGE_URI, "LOCAL");
		adminDefault.put("pms." + XSD_STORAGE_URI,
				"${spring.cloud.config.uri}/${spring.application.name}/${spring.profiles.active}/${spring.cloud.config.label}/");
		adminDefault.put(AUTH_POLICY_SCHEMA, "${" + XSD_STORAGE_URI + "}auth-policy-schema.json");
		adminDefault.put("pms.mosip.optional-languages", "ara,fra");
		adminDefault.put("pms.nested", "${only.in.admin}/x");
		adminDefault.put("unresolvable", "admin:unresolvable");
		adminDefault.put("pms.unresolvable", "${defined.nowhere}");
		adminDefault.put("pms.literal", "\\${not.a.placeholder}");
		host.getPropertySources().addLast(new MapPropertySource("applicationConfig", hostApplication));
		host.getPropertySources().addLast(new MapPropertySource("configserver:admin-default.properties", adminDefault));
		pmsCode = PmsCodeEnvironment.of(host);
	}

	@Test
	public void everyConflictingKeyResolvesToPmsValueForPmsCodeAndAdminValueForAdminCode() {
		assertEquals(25, PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS.size());
		for (String key : PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS) {
			String expected = XSD_STORAGE_URI.equals(key) ? PMS_XSD_STORAGE_URI : "pms:" + key;
			assertEquals(key, expected, pmsCode.getProperty(key));
			assertEquals(key, XSD_STORAGE_URI.equals(key) ? "LOCAL" : "admin:" + key, host.getProperty(key));
		}
	}

	@Test
	public void placeholdersInsidePmsValuesExpandFromPmsConfig() {
		assertEquals(PMS_XSD_STORAGE_URI + "auth-policy-schema.json", pmsCode.getProperty(AUTH_POLICY_SCHEMA));
		// the defect: the same value resolved against the application environment
		assertEquals("LOCALauth-policy-schema.json",
				host.resolvePlaceholders("${" + XSD_STORAGE_URI + "}auth-policy-schema.json"));
	}

	@Test
	public void keysPmsLacksComeFromTheApplicationEnvironment() {
		assertEquals("admin-only", pmsCode.getProperty("only.in.admin"));
		assertEquals("admin-only/x", pmsCode.getProperty("nested"));
		assertEquals("partner-management", pmsCode.getProperty("spring.application.name"));
		assertEquals(CONFIG_SERVER, pmsCode.getProperty("spring.cloud.config.uri"));
		assertEquals("fallback", pmsCode.getProperty("absent.everywhere", "fallback"));
		assertEquals(Integer.valueOf(7), pmsCode.getProperty("absent.everywhere", Integer.class, 7));
	}

	@Test
	public void unresolvablePmsValueThrowsAndNeverGivesAdminsValue() {
		assertEquals("admin:unresolvable", host.getProperty("unresolvable"));
		// also where the application environment is lenient about placeholders
		host.setIgnoreUnresolvableNestedPlaceholders(true);
		PmsCodeEnvironment view = PmsCodeEnvironment.of(host);
		assertThrows(IllegalArgumentException.class, () -> view.getProperty("unresolvable"));
		assertThrows(IllegalArgumentException.class, () -> view.getProperty("unresolvable", "x"));
		assertThrows(IllegalArgumentException.class, () -> view.getProperty("unresolvable", String.class));
		assertThrows(IllegalArgumentException.class, () -> view.getProperty("unresolvable", String.class, "x"));
		assertThrows(IllegalArgumentException.class, () -> view.getRequiredProperty("unresolvable"));
		assertThrows(IllegalArgumentException.class, () -> view.getRequiredProperty("unresolvable", String.class));
	}

	@Test
	public void resolverServesThePmsView() {
		assertSame(pmsCode, PmsPropertyResolver.select(pmsCode));
		assertTrue(PmsPropertyResolver.select(host) instanceof PmsCodeEnvironment);
		assertEquals("pms:mosip.iam.adapter.appid", PmsPropertyResolver.select(host).getProperty("mosip.iam.adapter.appid"));
		assertSame(host, pmsCode.getHost());
		assertNull(PmsCodeEnvironment.of(new StandardEnvironment()));
	}

	@Test
	public void pmsCodeIsBasePmsCodeOnly() {
		assertTrue(PmsInjectionConfig.isPmsCode(PartnerServiceImpl.class));
		assertTrue(PmsInjectionConfig.isPmsCode(PmsApiPathConfig.class));
		assertTrue(PmsInjectionConfig.isPmsCode(Probe.class));
		assertFalse(PmsInjectionConfig.isPmsCode(PmsReqResFilterConfig.class));
		assertFalse(PmsInjectionConfig.isPmsCode(PmsJacksonConfig.PmsJsonMessageConverter.class));
		assertFalse(PmsInjectionConfig.isPmsCode(PmsPropertyResolver.class));
		assertFalse(PmsInjectionConfig.isPmsCode(BulkDataUploadServiceImpl.class));
		assertFalse(PmsInjectionConfig.isPmsCode(null));
	}

	@Test
	public void resolverServesPmsInjectionPointsPmsFirstAndLeavesOthersAlone() {
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		ObjectMapper pmsMapper = new ObjectMapper();
		factory.registerSingleton(PmsJacksonConfig.PMS_OBJECT_MAPPER, pmsMapper);
		PmsAutowireCandidateResolver resolver = new PmsAutowireCandidateResolver(pmsCode);
		factory.setAutowireCandidateResolver(resolver);

		assertEquals("ara,fra", resolver.getSuggestedValue(descriptor(PartnerServiceImpl.class, "optionalLanguges")));
		assertSame(pmsCode, resolver.getSuggestedValue(descriptor(PartnerServiceImpl.class, "environment")));
		assertSame(pmsMapper, resolver.getSuggestedValue(descriptor(PartnerServiceImpl.class, "mapper")));

		assertEquals("${mosip.optional-languages}",
				resolver.getSuggestedValue(descriptor(BulkDataUploadServiceImpl.class, "optionalLanguages")));
		assertNull(resolver.getSuggestedValue(descriptor(PacketStatusUpdateServiceImpl.class, "environment")));
		assertNull(resolver.getSuggestedValue(descriptor(ResponseBodyAdviceConfig.class, "objectMapper")));
		assertEquals("${" + PmsReqResFilterConfig.URL_PATTERNS_PROPERTY + ":/*}",
				resolver.getSuggestedValue(descriptor(PmsReqResFilterConfig.class, "urlPatterns")));
		assertNull(resolver.getSuggestedValue(descriptor(Probe.class, "qualifiedMapper")));
	}

	@Test
	public void expressionsThatCannotBeResolvedPmsFirstAreLeftToTheApplication() {
		PmsAutowireCandidateResolver resolver = new PmsAutowireCandidateResolver(pmsCode);
		assertEquals("${defined.nowhere}", resolver.resolve("${defined.nowhere}"));
		assertEquals("${literal}", resolver.resolve("${literal}"));
		assertEquals("plain", resolver.resolve("plain"));
		assertEquals("${a}", new PmsAutowireCandidateResolver(null).resolve("${a}"));
		assertEquals("ara,fra", resolver.resolve("${mosip.optional-languages}"));
	}

	@Test
	public void pmsBeansGetPmsValuesEnvironmentMapperAndConfigurationProperties() {
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.setEnvironment(host);
			context.register(PmsInjectionConfig.class, ProbeConfig.class);
			context.refresh();
			Probe probe = context.getBean(Probe.class);
			assertEquals(PMS_XSD_STORAGE_URI + "auth-policy-schema.json", probe.authPolicySchema);
			assertEquals("pms:mosip.iam.adapter.appid", probe.appId);
			assertEquals("admin-only", probe.adminOnly);
			assertTrue(probe.environment instanceof PmsCodeEnvironment);
			assertSame(context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER), probe.mapper);
			assertSame(context.getBean("adminObjectMapper"), probe.qualifiedMapper);
			assertEquals("ara,fra", context.getBean(ProbeProperties.class).getOptionalLanguages());
			assertEquals("ara,fra,tam", context.getEnvironment().getProperty("mosip.optional-languages"));
		}
	}

	@Test
	public void withoutPmsEnvironmentOnlyTheMapperChanges() {
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			StandardEnvironment plain = new StandardEnvironment();
			plain.getPropertySources().addFirst(new MapPropertySource("plain", Map.of(AUTH_POLICY_SCHEMA, "s",
					"mosip.iam.adapter.appid", "a", "only.in.admin", "o", "mosip.optional-languages", "l")));
			context.setEnvironment(plain);
			context.register(PmsInjectionConfig.class, ProbeConfig.class);
			context.refresh();
			Probe probe = context.getBean(Probe.class);
			assertEquals("s", probe.authPolicySchema);
			assertSame(context.getEnvironment(), probe.environment);
			assertSame(context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER), probe.mapper);
			assertEquals("l", context.getBean(ProbeProperties.class).getOptionalLanguages());
		}
	}

	@Test
	public void unresolvablePmsValueInAnExpressionThrowsAndNeverGivesAdminsValue() {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("db.user", "admin-user");
		settings.put("pms.db.user", "part-of-value-${defined.nowhere}");
		settings.put("module.clientid", "admin-client");
		settings.put("pms.module.clientID", "${defined.nowhere}");
		settings.put("uses.db.user", "${db.user}");
		settings.put("circular", "admin-circular");
		settings.put("pms.circular", "${circular}");
		settings.put("plain.only", "${defined.nowhere}");
		PmsAutowireCandidateResolver resolver = resolverWith(settings);

		for (String expression : new String[] { "${unresolvable}", "${db.user}", "${db.user:fallback}",
				"${uses.db.user}", "#{'${db.user}'.trim()}", "${module.clientid}",
				"${defined.nowhere}${mosip.iam.adapter.appid}" }) {
			IllegalArgumentException failure = assertThrows(expression, IllegalArgumentException.class,
					() -> resolver.resolve(expression));
			assertTrue(expression, failure.getMessage().contains("'defined.nowhere'"));
			assertFalse(expression, failure.getMessage().contains("part-of-value"));
			assertFalse(expression, failure.getMessage().contains("admin"));
			assertNull(expression, failure.getCause());
		}
		assertThrows(IllegalArgumentException.class, () -> resolver.resolve("${circular}"));
		assertEquals("no prefixed entry: left to the application", "${plain.only}", resolver.resolve("${plain.only}"));
	}

	@Test
	public void literalPlaceholderInAPmsValueNeverGivesAdminsValue() {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("literal", "admin-literal");
		settings.put("plain.literal", "\\${not.a.placeholder}");
		PmsAutowireCandidateResolver resolver = resolverWith(settings);

		for (String expression : new String[] { "${literal}", "${literal:fallback}" }) {
			IllegalArgumentException failure = assertThrows(expression, IllegalArgumentException.class,
					() -> resolver.resolve(expression));
			assertFalse(expression, failure.getMessage().contains("admin-literal"));
			assertFalse(expression, failure.getMessage().contains("not.a.placeholder"));
		}
		assertEquals("no prefixed entry: left to the application", "${plain.literal}",
				resolver.resolve("${plain.literal}"));
	}

	@Test
	public void unresolvablePmsValueStopsTheContextAndIsNotBoundToAdminsValue() {
		host.getPropertySources().addFirst(new MapPropertySource("missing-languages",
				Map.of("pms.mosip.optional-languages", "${defined.nowhere}")));
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.setEnvironment(host);
			context.register(PmsInjectionConfig.class, ProbeConfig.class);
			context.refresh();
			// Boot's binder keeps an unresolvable placeholder as text, in standalone PMS too
			assertEquals("${defined.nowhere}", context.getBean(ProbeProperties.class).getOptionalLanguages());
		}
		host.getPropertySources().addFirst(new MapPropertySource("missing-app-id",
				Map.of("pms.mosip.iam.adapter.appid", "${defined.nowhere}")));
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.setEnvironment(host);
			context.register(PmsInjectionConfig.class, ProbeConfig.class);
			BeanCreationException failure = assertThrows(BeanCreationException.class, context::refresh);
			assertTrue(failure.getMostSpecificCause().getMessage().contains("'defined.nowhere'"));
		}
	}

	private PmsAutowireCandidateResolver resolverWith(Map<String, Object> settings) {
		host.getPropertySources().addFirst(new MapPropertySource("settings", settings));
		return new PmsAutowireCandidateResolver(PmsCodeEnvironment.of(host));
	}

	private static DependencyDescriptor descriptor(Class<?> type, String fieldName) {
		Field field = ReflectionUtils.findField(type, fieldName);
		return new DependencyDescriptor(field, true);
	}

	/** A PMS bean (its class is in {@code io.mosip.pms}). */
	static class Probe {

		@Value("${" + AUTH_POLICY_SCHEMA + "}")
		String authPolicySchema;

		@Value("${mosip.iam.adapter.appid}")
		String appId;

		@Value("${only.in.admin}")
		String adminOnly;

		@Autowired
		Environment environment;

		@Autowired
		ObjectMapper mapper;

		@Autowired
		@org.springframework.beans.factory.annotation.Qualifier("adminObjectMapper")
		ObjectMapper qualifiedMapper;
	}

	/** A PMS {@code @ConfigurationProperties} bean. */
	@ConfigurationProperties(prefix = "mosip")
	public static class ProbeProperties {

		private String optionalLanguages;

		public String getOptionalLanguages() {
			return optionalLanguages;
		}

		public void setOptionalLanguages(String optionalLanguages) {
			this.optionalLanguages = optionalLanguages;
		}
	}

	/**
	 * Registered explicitly; deliberately not a {@code @Configuration}, so the PMS-only test context
	 * ({@code PartnerManagementServiceTest}, which scans {@code io.mosip.pms.*}) never picks it up.
	 */
	@EnableConfigurationProperties(ProbeProperties.class)
	static class ProbeConfig {

		@Bean
		static PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer() {
			return new PropertySourcesPlaceholderConfigurer();
		}

		@Bean
		@Primary
		ObjectMapper adminObjectMapper() {
			return new ObjectMapper();
		}

		@Bean(name = PmsJacksonConfig.PMS_OBJECT_MAPPER, defaultCandidate = false)
		ObjectMapper pmsObjectMapper() {
			return new ObjectMapper();
		}

		@Bean
		Probe probe() {
			return new Probe();
		}
	}
}
