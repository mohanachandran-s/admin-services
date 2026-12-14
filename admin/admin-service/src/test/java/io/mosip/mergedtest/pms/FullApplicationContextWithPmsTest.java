package io.mosip.mergedtest.pms;

import static org.hamcrest.Matchers.endsWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.sql.DataSource;
import javax.validation.Validator;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.repository.core.support.RepositoryFactoryInformation;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.ControllerAdviceBean;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.handler.HandlerExceptionResolverComposite;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.commons.packet.config.PacketManagerConfig;
import io.mosip.commons.packet.impl.OnlinePacketCryptoServiceImpl;
import io.mosip.commons.packet.keeper.PacketKeeper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenHelper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenValidationHelper;
import io.mosip.kernel.datamapper.orika.impl.DataMapperImpl;
import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.mergedtest.support.PacketManagerTestConfig;
import io.mosip.pms.config.PmsModuleImportConfig;
import io.mosip.mergedadmin.web.ApiPathPrefixConfig;
import io.mosip.pms.config.PmsApiPathConfig;
import io.mosip.pms.config.PmsCacheManagerConfig;
import io.mosip.pms.config.PmsCodeEnvironment;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.ManagedType;

/**
 * PMS-INTO-ADMIN batch 11: the whole admin-service application (as in
 * {@code FullApplicationContextTest}) with partner management embedded
 * ({@code mosip.admin.module.pms.enabled=true}, {@link PmsModuleImportConfig} on).
 * <p>
 * The config client is off in admin's tests, so {@link PmsTestConfigInitializer} plays
 * the config server: it puts the local stack's configuration into the application
 * environment for PMS (an H2 database replaces PostgreSQL).
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
public class FullApplicationContextWithPmsTest {

	/**
	 * Same application as {@code FullApplicationContextTest.FullApplication}, except that
	 * kernel {@code AuthCodeProxyConfig} is scanned as in production (the PMS scan registers it
	 * anyway): the test {@code RestTemplate} beans are declared in {@link RestTemplates}, a
	 * member class, so they are registered before its fallback {@code restTemplate}, as the
	 * auth adapter's are in the application. This class lives outside the scanned
	 * {@code io.mosip.mergedadmin} packages so the other application tests never scan it.
	 */
	@SpringBootApplication(exclude = { DataSourceAutoConfiguration.class,
			DataSourceTransactionManagerAutoConfiguration.class, HibernateJpaAutoConfiguration.class })
	@ComponentScan(value = { "io.mosip.admin.*", "io.mosip.mergedadmin.*", "io.mosip.commons.*",
			"io.mosip.kernel.idvalidator.rid.*", "io.mosip.kernel.biometrics.*", "io.mosip.kernel.authcodeflowproxy.*",
			"io.mosip.masterdata.*", "io.mosip.kernel.core.datamapper.*", "io.mosip.kernel.core.websub.*",
			"io.mosip.kernel.idgenerator.regcenterid.*", "io.mosip.kernel.idgenerator.machineid.*",
			"io.mosip.kernel.websub.api.*", "io.mosip.kernel.applicanttype.*", "io.mosip.kernel.core.idgenerator.*",
			"io.mosip.kernel.core.logger.config" }, excludeFilters = {
					@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = { DataMapperImpl.class }),
					@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = { PacketManagerConfig.class }),
					@ComponentScan.Filter(type = FilterType.ASPECTJ, pattern = "io.mosip.kernel.lkeymanager.repository.*"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ, pattern = "io.mosip.masterdata.TestBootApplication"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ, pattern = "io.mosip.masterdata.config.TestConfig"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ,
							pattern = "io.mosip.masterdata.config.TestSecurityConfig"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ,
							pattern = "io.mosip.admin.packetstatusupdater.config.TestConfig") })
	@Import({ PmsModuleImportConfig.class, PacketManagerTestConfig.class })
	static class FullApplication {

		@Configuration(proxyBeanMethods = false)
		static class RestTemplates {

			@Bean
			public RestTemplate restTemplate() {
				RestTemplate restTemplate = new RestTemplate();
				MockRestServiceServer.createServer(restTemplate).expect(requestTo(endsWith("/applicanttype.mvel")))
						.andExpect(method(HttpMethod.GET))
						.andRespond(withSuccess().body("def getApplicantType() { return '000'; }"));
				return restTemplate;
			}

			@Bean
			public RestTemplate selfTokenRestTemplate() {
				return new RestTemplate();
			}
		}

		@Bean
		@Primary
		public OnlinePacketCryptoServiceImpl onlineCrypto() {
			return Mockito.mock(OnlinePacketCryptoServiceImpl.class);
		}

		@Bean
		@Primary
		public PacketKeeper packetKeeper() {
			return Mockito.mock(PacketKeeper.class);
		}

		@Bean
		public Validator validator() {
			return Mockito.mock(Validator.class);
		}

		// The adapter beans that pmsSelfTokenRestTemplate needs: its classes are on the test classpath, its beans are not.
		@Bean(defaultCandidate = false)
		public RestTemplate plainRestTemplate() {
			return Mockito.mock(RestTemplate.class);
		}

		@Bean(defaultCandidate = false)
		public WebClient plainWebClient() {
			return Mockito.mock(WebClient.class);
		}

		@Bean
		public TokenHelper tokenHelper() {
			return Mockito.mock(TokenHelper.class);
		}

		// from a FactoryBean: Spring would inject the @Autowired fields of a mock that a @Bean method returns
		@Bean
		public FactoryBean<TokenValidationHelper> tokenValidationHelper() {
			TokenValidationHelper mock = Mockito.mock(TokenValidationHelper.class);
			return new FactoryBean<>() {
				@Override
				public TokenValidationHelper getObject() {
					return mock;
				}

				@Override
				public Class<?> getObjectType() {
					return TokenValidationHelper.class;
				}
			};
		}
	}

	/** Local-stack config-server files, the source of the config-server files in production. */
	private static final Path LOCAL_STACK_CONFIG = Paths.get("..", "local-dev-setup", "deps", "mosip-config");

	/** First line of the partner management settings in {@code admin-default.properties}. */
	private static final String PMS_BLOCK = "# BEGIN partner management";

	/** Keys of the local stack's files that the admin test configuration decides alone. */
	private static final List<String> ADMIN_ONLY_PREFIXES = List.of("spring.", "server.", "management.", "hikari.",
			"hibernate.", "javax.persistence.", "mosip.iam.", "auth.", "mosip.security.", "logging.");

	/** Supplies the PMS config the config server would serve, with H2 in place of PostgreSQL. */
	public static class PmsTestConfigInitializer
			implements ApplicationContextInitializer<ConfigurableApplicationContext> {

		@Override
		public void initialize(ConfigurableApplicationContext context) {
			Map<String, Object> settings = missingPmsKeys();
			settings.put("javax.persistence.jdbc.driver", "org.h2.Driver");
			settings.put("javax.persistence.jdbc.url",
					// quoted: the local stack's lower-case schema name "pms" reaches the PMS datasource as is
					"jdbc:h2:mem:pmsdb;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;INIT=CREATE SCHEMA IF NOT EXISTS \"pms\"");
			settings.put("javax.persistence.jdbc.user", "sa");
			settings.put("javax.persistence.jdbc.password", "");
			settings.put("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
			settings.put("hibernate.show_sql", "false");
			addLocalStackConfig(context.getEnvironment(), settings);
		}

		/**
		 * Keycloak keys, environment variables and local values of the stack that its config-server files lack
		 * (test-only values).
		 */
		private static Map<String, Object> missingPmsKeys() {
			Map<String, Object> keys = PmsOwnConfigurationMergedContextTest.LocalStackPmsConfigInitializer
					.missingPmsKeys();
			String stubs = "http://localhost:8083";
			for (String key : List.of("keycloak.internal.url", "keycloak.external.url", "mosip.api.internal.url",
					"mosip.api.public.url", "mosip.kernel.authmanager.url", "mosip.kernel.auditmanager.url",
					"mosip.kernel.notification.url", "mosip.datashare.url", "mosip.esignet.service.url")) {
				keys.put(key, stubs);
			}
			keys.put("mosip.database.hostname.override", "localhost");
			keys.put("mosip.database.port.override", "5456");
			keys.put("mosip.websub.url", "http://localhost:9191");
			keys.put("mosip.kernel.keymanager.url", "http://localhost:8089");
			keys.put("mosip.kernel.masterdata.url", "http://localhost:8086");
			return keys;
		}
	}

	/**
	 * Gives PMS the configuration it has in admin-service on the local stack, while admin keeps its test
	 * configuration. The two differ in more settings than in production, so every setting of the stack's
	 * {@code admin-default}, {@code kernel-default} and {@code application-default} files gets the prefix
	 * {@code pms.} here, in the highest source. The settings admin sees too in production are added below every
	 * other source under their plain names.
	 *
	 * @param host     the application environment
	 * @param settings PMS values above those of the files, by plain name
	 */
	static void addLocalStackConfig(ConfigurableEnvironment host, Map<String, Object> settings) {
		Map<String, Object> files = load("application-default.properties");
		Map<String, Object> plain = new LinkedHashMap<>(files);
		files.putAll(load("kernel-default.properties"));
		files.putAll(load("admin-default.properties"));
		Map<String, Object> prefixed = new LinkedHashMap<>();
		files.forEach((key, value) -> prefixed.put(PmsCodeEnvironment.PREFIX + key, value));
		files.forEach((key, value) -> {
			if (key.startsWith(PmsCodeEnvironment.PREFIX)) {
				prefixed.put(key, value);
			}
		});
		settings.forEach((key, value) -> prefixed.put(PmsCodeEnvironment.PREFIX + key, value));
		// no background renewal of the PMS token in the tests
		prefixed.put(PmsCodeEnvironment.PREFIX + "mosip.iam.adapter.self-token-renewal-enable", "false");
		host.getPropertySources().addFirst(new MapPropertySource("pmsTestPrefixed", prefixed));

		Map<String, Object> block = load("admin-default.properties", PMS_BLOCK);
		plain.putAll(block);
		plain.putAll(settings);
		plain.keySet().removeIf(key -> ADMIN_ONLY_PREFIXES.stream().anyMatch(key::startsWith));
		host.getPropertySources().addLast(new MapPropertySource("pmsTestPlain", plain));
		// secrets the stack passes as environment variables stay unresolved here
		host.setIgnoreUnresolvableNestedPlaceholders(true);
	}

	private static Map<String, Object> load(String file) {
		return load(file, "");
	}

	/** The settings of a local-stack file from the line that starts with {@code from}. */
	private static Map<String, Object> load(String file, String from) {
		Path path = LOCAL_STACK_CONFIG.resolve(file);
		try {
			String text = Files.readString(path, StandardCharsets.ISO_8859_1);
			Properties properties = new Properties();
			properties.load(new StringReader(text.substring(text.indexOf(from))));
			Map<String, Object> map = new LinkedHashMap<>();
			properties.stringPropertyNames().forEach(key -> map.put(key, properties.getProperty(key)));
			return map;
		} catch (IOException e) {
			throw new IllegalStateException("Cannot read " + path.toAbsolutePath(), e);
		}
	}

	@MockitoBean
	private io.mosip.admin.packetstatusupdater.util.AuditUtil adminAuditUtil;

	@MockitoBean
	private io.mosip.masterdata.utils.AuditUtil masterdataAuditUtil;

	@Autowired
	private ConfigurableApplicationContext context;

	@Autowired
	private RequestMappingHandlerMapping requestMappingHandlerMapping;

	@Autowired
	private CacheManager injectedCacheManager;

	@Test
	public void contextStartsWithPmsEmbedded() {
		for (String name : List.of("pmsDataSource", "pmsEntityManagerFactory", "pmsTransactionManager",
				"pmsJobRepository", "pmsJobLauncher", "pmsPropertyResolver", "partnerManagerServiceModule",
				"policyManagerServiceModule", "adminServiceModule", "masterdataServiceModule")) {
			assertTrue("Expected bean '" + name + "' is missing", context.containsBean(name));
		}
		assertEquals(4, context.getBeansOfType(ServiceModule.class).size());
		// the standalone application class is not scanned into admin
		assertTrue(context.getBeanNamesForType(io.mosip.pms.service.PartnerManagementService.class).length == 0);
	}

	/**
	 * PMS-only keys (here the datasource schema, which admin does not set) must not resolve
	 * in the application environment: admin's master datasource reads the same key.
	 */
	@Test
	public void pmsKeysDoNotReachTheApplicationEnvironment() {
		assertEquals(null, context.getEnvironment().getProperty("javax.persistence.jdbc.schema"));
		assertFalse(Binder.get(context.getEnvironment()).bind("javax.persistence.jdbc.schema", String.class).isBound());
	}

	@Test
	public void noKernelComponentIsRegisteredTwice() {
		ConfigurableListableBeanFactory factory = context.getBeanFactory();
		Map<String, Set<String>> namesByClass = new TreeMap<>();
		for (String name : factory.getBeanDefinitionNames()) {
			BeanDefinition definition = factory.getBeanDefinition(name);
			String type = definition.getBeanClassName();
			if (type != null && definition.getFactoryMethodName() == null && type.startsWith("io.mosip.")) {
				namesByClass.computeIfAbsent(type, k -> new TreeSet<>()).add(name);
			}
		}
		namesByClass.values().removeIf(names -> names.size() < 2);
		assertTrue("Components registered under several names: " + namesByClass, namesByClass.isEmpty());
	}

	@Test
	public void adminKeepsItsAntPathMatcher() {
		// Spring MVC's own mvcPathMatcher (WebMvcConfigurationSupport, an AntPathMatcher by
		// default) exists in every MVC context, admin's alone included; every other
		// AntPathMatcher (kernel AuthCodeProxyConfig's; PMS has none of its own and uses admin's) must not.
		String[] matchers = context.getBeanNamesForType(AntPathMatcher.class);
		StringBuilder sources = new StringBuilder();
		for (String name : matchers) {
			sources.append(name).append('=').append(context.getBeanFactory().getBeanDefinition(name).getResourceDescription())
					.append("; ");
		}
		assertEquals(sources.toString(), Set.of("antPathMatcher", "mvcPathMatcher"), Set.of(matchers));
		assertTrue(sources.toString(), String.valueOf(context.getBeanFactory().getBeanDefinition("mvcPathMatcher")
				.getResourceDescription()).contains("WebMvcAutoConfiguration$EnableWebMvcConfiguration"));
		BeanDefinition definition = context.getBeanFactory().getBeanDefinition("antPathMatcher");
		assertTrue(definition.getResourceDescription(),
				String.valueOf(definition.getResourceDescription()).contains("mergedadmin"));
	}

	@Test
	public void batchJobsDoNotRunAtStartupAndAdminKeepsItsJobRepository() {
		assertEquals("false", context.getEnvironment().getProperty("spring.batch.job.enabled"));
		for (String runner : context.getBeanNamesForType(ApplicationRunner.class)) {
			assertFalse("Job launching runner present: " + runner,
					context.getType(runner).getName().contains("JobLauncherApplicationRunner"));
		}
		Map<String, Job> jobs = context.getBeansOfType(Job.class);
		assertEquals("PMS jobs: " + jobs.keySet(), 11, jobs.size());
		for (String name : jobs.keySet()) {
			assertTrue(name, String.valueOf(context.getBeanFactory().getBeanDefinition(name).getResourceDescription())
					.contains("io/mosip/pms/"));
		}
		assertNotSame(context.getBean("pmsJobRepository"), context.getBean(JobRepository.class));
		assertTrue(context.containsBean("asyncJobLauncher"));
	}

	@Test
	public void pmsRepositoriesUseThePmsPersistenceUnitAndAdminRepositoriesTheirOwn() {
		EntityManagerFactory pmsFactory = context.getBean("pmsEntityManagerFactory", EntityManagerFactory.class);
		EntityManagerFactory masterFactory = context.getBean("masterEntityManagerFactory", EntityManagerFactory.class);
		Set<Class<?>> pmsEntities = javaTypes(pmsFactory);
		Set<Class<?>> masterEntities = javaTypes(masterFactory);
		assertTrue(masterEntities.stream().noneMatch(type -> type.getName().startsWith("io.mosip.pms.")));
		assertTrue(pmsEntities.stream().allMatch(type -> type.getName().startsWith("io.mosip.pms.")));
		int pmsRepositories = 0;
		Set<String> wrong = new TreeSet<>();
		for (String factoryName : context.getBeanNamesForType(RepositoryFactoryInformation.class)) {
			String name = factoryName.startsWith("&") ? factoryName.substring(1) : factoryName;
			RepositoryFactoryInformation<?, ?> information = (RepositoryFactoryInformation<?, ?>) context
					.getBean("&" + name);
			boolean pms = information.getRepositoryInformation().getRepositoryInterface().getName()
					.startsWith("io.mosip.pms.");
			Object transactionManager = context.getBeanFactory().getBeanDefinition(name).getPropertyValues()
					.get("transactionManager");
			Class<?> domain = information.getEntityInformation().getJavaType();
			if (pms) {
				pmsRepositories++;
				if (!"pmsTransactionManager".equals(transactionManager) || !pmsEntities.contains(domain)) {
					wrong.add(name + " tx=" + transactionManager + " entity=" + domain.getName());
				}
			} else if (!"masterTxManager".equals(transactionManager) || !masterEntities.contains(domain)) {
				wrong.add(name + " tx=" + transactionManager + " entity=" + domain.getName());
			}
		}
		assertTrue("No PMS repositories", pmsRepositories > 0);
		assertTrue("Repositories on the wrong persistence unit: " + wrong, wrong.isEmpty());
		assertEquals(Set.of("masterDataSource", "pmsDataSource"), context.getBeansOfType(DataSource.class).keySet());
		assertEquals(Set.of("masterTxManager", "pmsTransactionManager"),
				context.getBeansOfType(PlatformTransactionManager.class).keySet());
	}

	@Test
	public void adminPrimaryBeansAreUnchanged() {
		assertSame(context.getBean("serializingObjectMapper"), context.getBean(ObjectMapper.class));
		assertFalse(context.getBeanFactory().getBeanDefinition("authRestTemplate").isPrimary());
		assertNotSame(context.getBean("pmsCacheManager"), context.getBean(CacheManager.class));
		assertNotSame(context.getBean("pmsObjectMapper"), context.getBean(ObjectMapper.class));
	}

	@Test
	public void pmsCacheManagerIsSeparate() {
		String pms = PmsCacheManagerConfig.PMS_CACHE_MANAGER;
		CacheManager admin = context.getBean("cacheManager", CacheManager.class);
		CacheManager pmsManager = context.getBean(pms, CacheManager.class);
		assertNotSame(admin, pmsManager);
		assertTrue(context.getBeanFactory().containsBeanDefinition(pms));
		assertFalse(Arrays.asList(context.getBeanFactory().getAliases("cacheManager")).contains(pms));
		assertFalse(context.getBeanFactory().getBeanDefinition(pms).isAutowireCandidate());
		assertSame(admin, injectedCacheManager);
		assertSame(admin, context.getBean(CacheManager.class));
	}

	@Test
	public void pmsControllersAreServedUnderThePartnerAndPolicyPrefixes() {
		Set<String> wrongPrefix = new TreeSet<>();
		int partner = 0;
		int policy = 0;
		for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : requestMappingHandlerMapping.getHandlerMethods()
				.entrySet()) {
			Class<?> type = entry.getValue().getBeanType();
			String expected;
			if (PmsApiPathConfig.isPolicyController(type)) {
				expected = PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX + "/";
				policy++;
			} else if (type.getName().startsWith("io.mosip.pms.")) {
				expected = PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX + "/";
				partner++;
			} else if (type.getName().startsWith("io.mosip.admin.")) {
				expected = ApiPathPrefixConfig.ADMIN_PREFIX + "/";
			} else {
				continue;
			}
			for (String pattern : entry.getKey().getPatternValues()) {
				if (!pattern.startsWith(expected)) {
					wrongPrefix.add(type.getSimpleName() + " -> " + pattern);
				}
			}
		}
		assertTrue("No partner mappings", partner > 0);
		assertTrue("No policy mappings", policy > 0);
		assertTrue("Endpoints served outside their prefix: " + wrongPrefix, wrongPrefix.isEmpty());
	}

	/**
	 * FCR1R-MINOR-1: in the running application the PMS policy error handler is consulted before the kernel's
	 * {@code AuthAdapterExceptionHandler} and {@code AuthCodeProxyExceptionHandler} (all three are
	 * {@code @Order(HIGHEST_PRECEDENCE)}), as in standalone PMS. The key order of
	 * {@link ExceptionHandlerExceptionResolver#getExceptionHandlerAdviceCache()} is the order advices are consulted.
	 * Fails without {@code PmsModuleImportConfig.pmsPolicyAdviceOrderPostProcessor()}.
	 */
	@Test
	public void pmsPolicyAdviceIsConsultedBeforeTheKernelAuthAdvices() {
		ExceptionHandlerExceptionResolver resolver = exceptionHandlerExceptionResolver();
		List<String> order = new java.util.ArrayList<>();
		for (ControllerAdviceBean advice : resolver.getExceptionHandlerAdviceCache().keySet()) {
			order.add(advice.getBeanType() == null ? advice.toString() : advice.getBeanType().getName());
		}
		int policy = order.indexOf(io.mosip.pms.policy.errorMessages.ApiExceptionHandler.class.getName());
		assertTrue("PMS policy advice missing: " + order, policy >= 0);
		assertEquals(io.mosip.pms.policy.errorMessages.ApiExceptionHandler.class,
				org.springframework.util.ClassUtils.getUserClass(context.getType("pmsPolicyApiExceptionHandler")));
		int checked = 0;
		for (Class<?> kernel : List.of(io.mosip.kernel.auth.defaultadapter.exception.AuthAdapterExceptionHandler.class,
				io.mosip.kernel.authcodeflowproxy.api.exception.AuthCodeProxyExceptionHandler.class)) {
			if (context.getBeanNamesForType(kernel).length == 0) {
				// not registered in this application context: nothing to order against
				continue;
			}
			int index = order.indexOf(kernel.getName());
			assertTrue(kernel.getName() + " missing from the advice order: " + order, index >= 0);
			assertTrue(kernel.getName() + " is consulted before the PMS policy advice: " + order, policy < index);
			checked++;
		}
		assertTrue("No kernel advice in the context to order against: " + order, checked > 0);
	}

	/**
	 * The resolver the dispatcher consults: the {@link ExceptionHandlerExceptionResolver} inside Spring MVC's
	 * {@code handlerExceptionResolver} composite. The {@code pmsLoginExceptionResolver} bean of the same type
	 * answers the PMS login's child controller only and is not this one.
	 */
	private ExceptionHandlerExceptionResolver exceptionHandlerExceptionResolver() {
		HandlerExceptionResolverComposite composite = context.getBean("handlerExceptionResolver",
				HandlerExceptionResolverComposite.class);
		for (HandlerExceptionResolver resolver : composite.getExceptionResolvers()) {
			if (resolver instanceof ExceptionHandlerExceptionResolver exceptionHandlerResolver) {
				return exceptionHandlerResolver;
			}
		}
		throw new AssertionError("No ExceptionHandlerExceptionResolver in " + composite.getExceptionResolvers());
	}

	private static Set<Class<?>> javaTypes(EntityManagerFactory factory) {
		Set<Class<?>> types = new java.util.HashSet<>();
		for (ManagedType<?> type : factory.getMetamodel().getManagedTypes()) {
			types.add(type.getJavaType());
		}
		return types;
	}
}
