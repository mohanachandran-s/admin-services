package io.mosip.mergedtest.hotlist;

import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.ADMIN_CLIENT;
import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.HOTLIST_CLIENT;
import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.as;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.validation.Validator;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import io.mosip.commons.packet.config.PacketManagerConfig;
import io.mosip.commons.packet.impl.OnlinePacketCryptoServiceImpl;
import io.mosip.commons.packet.keeper.PacketKeeper;
import io.mosip.hotlist.config.HotlistModuleImportConfig;
import io.mosip.hotlist.config.HotlistSecurityEnvironmentPostProcessor;
import io.mosip.hotlist.event.HotlistEventHandler;
import io.mosip.hotlist.helper.AuditHelper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenHelper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenValidationHelper;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.core.websub.spi.PublisherClient;
import io.mosip.kernel.datamapper.orika.impl.DataMapperImpl;
import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.mergedadmin.security.AdminAudienceCapture;
import io.mosip.mergedadmin.security.ModuleAudienceGuardConfig;
import io.mosip.mergedadmin.security.ModuleAudienceGuardFilter;
import io.mosip.mergedtest.pms.FullApplicationContextWithPmsTest;
import io.mosip.mergedtest.support.PacketManagerTestConfig;
import io.mosip.pms.config.PmsModuleImportConfig;
import io.mosip.pms.config.PmsSecurityEnvironmentPostProcessor;

/**
 * HOTLIST-INTO-ADMIN batch E, both modules on (plan-review condition 5, C2, B1/F2 with PMS on): the whole application
 * with hotlist and partner management embedded. PMS gets its configuration as in
 * {@link FullApplicationContextWithPmsTest} (its {@code PmsTestConfigInitializer}, which runs after the environment
 * post-processors), hotlist the values of {@link HotlistContextTestSupport}.
 * <p>
 * The application class repeats {@code FullApplicationContextWithPmsTest.FullApplication} (package-private there, and
 * that test stays unchanged), plus {@link HotlistModuleImportConfig}.
 */
@SpringBootTest(classes = FullApplicationContextWithHotlistAndPmsTest.FullApplication.class, properties = {
		PmsModuleImportConfig.ENABLED_PROPERTY + "=true", HotlistModuleImportConfig.ENABLED_PROPERTY + "=true",
		"mosip.hotlist.datasource.driverClassName=org.h2.Driver",
		"mosip.hotlist.datasource.url=jdbc:h2:mem:hotlistpms;DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:hotlist-schema.sql'",
		"mosip.hotlist.datasource.username=sa", "mosip.hotlist.datasource.password=",
		"mosip.hotlist.topic-to-publish=MOSIP_HOTLIST", "mosip.hotlist.crypto.app-id=ADMIN_SERVICES",
		"mosip.hotlist.crypto.ref-id=hotlist_service", "mosip.hotlist.allowedIdTypes=UIN,VID",
		"mosip.hotlist.cleanup-schedule.init-delay=24", "mosip.hotlist.cleanup-schedule.fixed-rate=24",
		"mosip.role.admin.hotlist.postHotlistBlock=HOTLIST_ADMIN",
		"mosip.role.admin.hotlist.getHotlistStatus=HOTLIST_ADMIN",
		"mosip.role.admin.hotlist.postHotlistUnblock=HOTLIST_ADMIN" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
@AutoConfigureMockMvc
class FullApplicationContextWithHotlistAndPmsTest {

	/** {@code FullApplicationContextWithPmsTest.FullApplication} with hotlist imported as well. */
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
	@Import({ PmsModuleImportConfig.class, HotlistModuleImportConfig.class, PacketManagerTestConfig.class })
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

	@MockitoBean
	io.mosip.admin.packetstatusupdater.util.AuditUtil adminAuditUtil;

	@MockitoBean
	io.mosip.masterdata.utils.AuditUtil masterdataAuditUtil;

	@MockitoBean
	PublisherClient<String, EventModel, HttpHeaders> publisher;

	/** By name: the PMS context also holds {@code plainWebClient}, which is no default candidate. */
	@MockitoBean(name = "webClient")
	WebClient webClient;

	@MockitoBean
	AuditHelper auditHelper;

	@MockitoBean
	HotlistEventHandler eventHandler;

	@Autowired
	private ApplicationContext context;

	@Autowired
	private ConfigurableEnvironment environment;

	@Autowired
	private MockMvc mockMvc;

	@Test
	void bothModulesRunSideBySide() {
		Set<String> modules = context.getBeansOfType(ServiceModule.class).keySet();
		for (String name : List.of("hotlistServiceModule", "partnerManagerServiceModule", "policyManagerServiceModule",
				"adminServiceModule", "masterdataServiceModule")) {
			assertTrue(modules.contains(name), name + " in " + modules);
		}
		assertTrue(context.containsBean("hotlistObjectMapper"));
		assertTrue(context.containsBean("pmsObjectMapper"));
	}

	/**
	 * Condition 5: here the PMS settings arrive after the environment post-processors (as in
	 * {@link FullApplicationContextWithPmsTest}), so the PMS security post-processor sees only the test
	 * configuration's {@code pms.} keys. Whatever it wrote, admin's own audience list is captured before any union, and
	 * the guard holds the hotlist rule.
	 */
	@Test
	void adminAudienceIsAdminsOwnListWithBothModulesOn() {
		assertEquals("mosip-regproc-client,mosip-prereg-client,mosip-admin-client",
				environment.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("true", environment.getProperty(ModuleAudienceGuardConfig.HOTLIST_GUARD));
		assertTrue(environment.getPropertySources().contains(HotlistSecurityEnvironmentPostProcessor.SOURCE_NAME));
		FilterRegistrationBean<?> registration = context.getBean(ModuleAudienceGuardConfig.FILTER_BEAN,
				FilterRegistrationBean.class);
		assertTrue(registration.getFilter() instanceof ModuleAudienceGuardFilter);
		boolean pmsGuard = "true".equals(environment.getProperty(ModuleAudienceGuardConfig.PMS_GUARD));
		assertEquals(pmsGuard, environment.getPropertySources().contains(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME));
		assertEquals(pmsGuard ? 2 : 1, ((ModuleAudienceGuardFilter) registration.getFilter()).getRules().size());
		// one guard registration in every state (R3-C3): hotlist on means the module filter, never PMS's own
		assertFalse(context.containsBean("pmsAudienceGuardFilter"));
	}

	@Test
	void hotlistTokenGets200OnHotlistOnly() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.response.status").value("UNBLOCKED"));
		for (String path : List.of("/v1/admin/packetstatusupdate", "/v1/masterdata/languages",
				"/v1/partnermanager/partners", "/v1/policymanager/policies")) {
			mockMvc.perform(get(path).with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN", "GLOBAL_ADMIN"))))
					.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errors[0].errorCode").value("KER-ATH-401"));
		}
	}

	@Test
	void adminOnlyTokenGets401OnHotlist() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(ADMIN_CLIENT, "HOTLIST_ADMIN"))))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errors[0].errorCode").value("KER-ATH-401"));
	}

	/**
	 * C2 with PMS on: the policy advice moved first by PMS does not take hotlist's role failures.
	 * <p>
	 * This context leaves out the auth adapter, so the role failure reaches hotlist's own handler: ADM-HTL-012 with
	 * HTTP 200. The real application answers KER-ATH-403 with HTTP 403 (the adapter's advice), as standalone hotlist
	 * did; the API test rig checks that (TC_Hotlist_NoRole_01/02).
	 * </p>
	 */
	@Test
	void roleFailureOnHotlistIsAdmHtl012WithStatus200() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(HOTLIST_CLIENT, "INDIVIDUAL"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-012"));
	}

	@Test
	void unknownHotlistPathKeepsAdmHtl004() throws Exception {
		mockMvc.perform(get("/v1/hotlist/no-such-path").with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-004"));
	}

	/**
	 * Condition 5, start-up: PMS on with none of its {@code pms.} settings stops the start with PMS's own message,
	 * hotlist on or not. No configuration file is read, so only the values below exist.
	 */
	@Test
	void pmsOnWithoutPmsKeysStopsTheStartWithThePmsMessage() {
		Map<String, Object> values = new HashMap<>();
		values.put("spring.config.location", "optional:classpath:/no-such-config-dir/");
		values.put("spring.application.name", "admin-service");
		values.put(PmsModuleImportConfig.ENABLED_PROPERTY, "true");
		values.put(HotlistModuleImportConfig.ENABLED_PROPERTY, "true");
		values.put("auth.server.admin.allowed.audience", ADMIN_CLIENT);
		values.put(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, HOTLIST_CLIENT);
		SpringApplication application = new SpringApplication(Object.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		application.setDefaultProperties(values);
		IllegalStateException failure = assertThrows(IllegalStateException.class, application::run);
		assertTrue(failure.getMessage().startsWith("Partner management settings are missing"), failure.getMessage());
		assertTrue(failure.getMessage().contains("pms.javax.persistence.jdbc.url"), failure.getMessage());
		assertSame(IllegalStateException.class, failure.getClass());
	}
}
