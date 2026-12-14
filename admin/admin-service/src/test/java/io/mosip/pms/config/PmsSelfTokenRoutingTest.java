package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.kernel.auth.defaultadapter.config.SelfTokenRenewalTaskExecutor;
import io.mosip.kernel.auth.defaultadapter.config.SelfTokenRestInterceptor;
import io.mosip.kernel.auth.defaultadapter.helper.TokenHelper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenValidationHelper;
import io.mosip.kernel.auth.defaultadapter.model.TokenHolder;
import io.mosip.pms.device.util.AuditUtil;

/**
 * PMS-INTO-ADMIN batch 14 (C1): inside admin-service, PMS self-token calls carry a token issued to
 * PMS's client id, admin's calls (the adapter's {@code selfTokenRestTemplate}, built here as the
 * adapter's {@code BeanConfig} builds it) carry admin's. The token endpoint and the called service
 * are {@link MockRestServiceServer}s; no network.
 */
public class PmsSelfTokenRoutingTest {

	private static final String TOKEN_URL = "http://iam.local/auth/realms/mosip/protocol/openid-connect/token";

	private static final String AUDIT_URL = "http://audit.local/v1/auditmanager/audits";

	private final ApplicationContextRunner embedded = new ApplicationContextRunner()
			.withPropertyValues("spring.application.name=admin-service",
					"mosip.iam.adapter.clientid=mosip-admin-client", "mosip.iam.adapter.clientsecret=admin-secret",
					"mosip.iam.adapter.appid=admin")
			.withInitializer(context -> context.getEnvironment().getPropertySources().addLast(pmsSettings()))
			.withInitializer(PmsSelfTokenRoutingTest::registerAdapterHelpers)
			.withUserConfiguration(AdapterBeans.class, PmsPropertyResolver.class, PmsSelfTokenConfig.class);

	@Test
	public void pmsCallsCarryPmsTokenAndAdminCallsAdminToken() {
		embedded.run(context -> {
			MockRestServiceServer iam = MockRestServiceServer
					.bindTo(context.getBean("plainRestTemplate", RestTemplate.class)).ignoreExpectOrder(true).build();
			iam.expect(once(), requestTo(TOKEN_URL)).andExpect(method(HttpMethod.POST))
					.andExpect(content().formDataContains(Map.of("grant_type", "client_credentials", "client_id",
							"mosip-pms-client", "client_secret", "pms-secret")))
					.andRespond(token("pms-token"));
			iam.expect(once(), requestTo(TOKEN_URL)).andExpect(method(HttpMethod.POST))
					.andExpect(content().formDataContains(Map.of("grant_type", "client_credentials", "client_id",
							"mosip-admin-client", "client_secret", "admin-secret")))
					.andRespond(token("admin-token"));

			RestTemplate pms = context.getBean(PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE, RestTemplate.class);
			RestTemplate admin = context.getBean("selfTokenRestTemplate", RestTemplate.class);
			MockRestServiceServer pmsTarget = MockRestServiceServer.bindTo(pms).build();
			pmsTarget.expect(once(), requestTo(AUDIT_URL)).andExpect(header("Cookie", "Authorization=pms-token"))
					.andRespond(withSuccess());
			pmsTarget.expect(once(), requestTo(AUDIT_URL)).andExpect(header("Cookie", "Authorization=pms-token"))
					.andRespond(withSuccess());
			MockRestServiceServer adminTarget = MockRestServiceServer.bindTo(admin).build();
			adminTarget.expect(once(), requestTo(AUDIT_URL)).andExpect(header("Cookie", "Authorization=admin-token"))
					.andRespond(withSuccess());

			pms.postForEntity(AUDIT_URL, "{}", String.class);
			admin.postForEntity(AUDIT_URL, "{}", String.class);
			pms.postForEntity(AUDIT_URL, "{}", String.class);

			iam.verify();
			pmsTarget.verify();
			adminTarget.verify();
			PmsSelfTokenInterceptor interceptor = (PmsSelfTokenInterceptor) pms.getInterceptors().get(0);
			assertEquals("pms-token", interceptor.getCachedToken().getToken());
			assertEquals(1, pms.getInterceptors().size());
		});
	}

	@Test
	public void unauthorizedPmsCallGetsANewPmsTokenAndIsRetried() {
		embedded.run(context -> {
			MockRestServiceServer iam = MockRestServiceServer
					.bindTo(context.getBean("plainRestTemplate", RestTemplate.class)).build();
			iam.expect(once(), requestTo(TOKEN_URL))
					.andExpect(content().formDataContains(Map.of("client_id", "mosip-pms-client")))
					.andRespond(token("pms-token"));
			iam.expect(once(), requestTo(TOKEN_URL))
					.andExpect(content().formDataContains(Map.of("client_id", "mosip-pms-client")))
					.andRespond(token("pms-token-2"));
			RestTemplate pms = context.getBean(PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE, RestTemplate.class);
			MockRestServiceServer target = MockRestServiceServer.bindTo(pms).build();
			target.expect(once(), requestTo(AUDIT_URL)).andExpect(header("Cookie", "Authorization=pms-token"))
					.andRespond(withUnauthorizedRequest());
			target.expect(once(), requestTo(AUDIT_URL)).andExpect(header("Cookie", "Authorization=pms-token-2"))
					.andRespond(withSuccess());

			assertEquals(200, pms.postForEntity(AUDIT_URL, "{}", String.class).getStatusCode().value());

			iam.verify();
			target.verify();
		});
	}

	@Test
	public void renewalTaskUsesPmsHolderAndPmsSettings() {
		embedded.run(context -> {
			RestTemplate pms = context.getBean(PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE, RestTemplate.class);
			PmsSelfTokenInterceptor interceptor = (PmsSelfTokenInterceptor) pms.getInterceptors().get(0);
			SelfTokenRenewalTaskExecutor renewal = interceptor.getRenewalTaskExecutor();
			assertSame(interceptor.getCachedToken(), ReflectionTestUtils.getField(renewal, "cachedTokenObject"));
			assertEquals("mosip-pms-client", ReflectionTestUtils.getField(renewal, "clientID"));
			assertEquals("partner", ReflectionTestUtils.getField(renewal, "appID"));
			assertEquals(15, ReflectionTestUtils.getField(renewal, "renewalBeforeExpiryInterval"));
			assertEquals(5, ReflectionTestUtils.getField(renewal, "tokenExpiryCheckFrequency"));
			assertEquals(Boolean.FALSE, ReflectionTestUtils.getField(renewal, "isRenewalEnable"));
		});
	}

	@Test
	public void suffixedPmsCredentialsWinAsForStandalonePms() {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addFirst(pmsSettings());
		host.getPropertySources().addFirst(new MapPropertySource("suffixed",
				Map.of("pms.mosip.iam.adapter.clientid.partner-management", "suffixed-pms-client")));
		SelfTokenRenewalTaskExecutor renewal = PmsSelfTokenInterceptor.createRenewalTaskExecutor(PmsCodeEnvironment.of(host),
				PmsConfigEnvironmentPostProcessor.APPLICATION_NAME, new TokenHolder<>(), WebClient.create(),
				new TokenHelper());
		assertEquals("suffixed-pms-client", ReflectionTestUtils.getField(renewal, "clientID"));
	}

	@Test
	public void noPmsTemplateStandaloneOrWithoutTheAdapter() {
		embedded.withClassLoader(new FilteredClassLoader(SelfTokenRestInterceptor.class))
				.run(context -> assertFalse(context.containsBean(PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE)));
	}

	@Test
	public void pmsTemplateIsNotADefaultCandidate() {
		embedded.run(context -> assertFalse(((AbstractBeanDefinition) context.getBeanFactory()
				.getBeanDefinition(PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE)).isDefaultCandidate()));
	}

	@Test
	public void auditUtilUsesPmsTemplateOnlyWhenItExists() {
		AuditUtil auditUtil = new AuditUtil();
		RestTemplate selfToken = new RestTemplate();
		ReflectionTestUtils.setField(auditUtil, "restTemplate", selfToken);
		assertSame(selfToken, ReflectionTestUtils.invokeMethod(auditUtil, "selfTokenRestTemplate"));
		RestTemplate pms = new RestTemplate();
		ReflectionTestUtils.setField(auditUtil, "pmsSelfTokenRestTemplate", pms);
		assertSame(pms, ReflectionTestUtils.invokeMethod(auditUtil, "selfTokenRestTemplate"));
	}

	@Test
	public void requestFactoryFollowsPmsSelfTokenSettings() throws Exception {
		assertNotNull(PmsSelfTokenConfig.requestFactory(new MockEnvironment()));
		assertNotNull(PmsSelfTokenConfig.requestFactory(new MockEnvironment()
				.withProperty(PmsSelfTokenConfig.SSL_BYPASS, "false").withProperty(PmsSelfTokenConfig.SOCKET_TIMEOUT, "1000")
				.withProperty(PmsSelfTokenConfig.MAX_CONNECTION_PER_ROUTE, "5")
				.withProperty(PmsSelfTokenConfig.TOTAL_MAX_CONNECTIONS, "10")));
	}

	private static org.springframework.test.web.client.ResponseCreator token(String token) {
		return withSuccess("{\"access_token\":\"" + token + "\"}", MediaType.APPLICATION_JSON);
	}

	/** The PMS settings that differ from admin's, as admin-default.properties has them: under the prefix. */
	static MapPropertySource pmsSettings() {
		return new MapPropertySource("partnerManagementBlock",
				Map.of("pms.spring.application.name", "partner-management", "pms.mosip.iam.adapter.clientid",
						"mosip-pms-client", "pms.mosip.iam.adapter.clientsecret", "pms-secret",
						"pms.mosip.iam.adapter.appid", "partner", "pms.mosip.iam.adapter.renewal-before-expiry-interval", "15",
						"pms.mosip.iam.adapter.self-token-renewal-enable", "false"));
	}

	/**
	 * The adapter helpers, registered as ready singletons: as beans they would get the adapter's
	 * own injection, which needs the whole adapter configuration.
	 */
	static void registerAdapterHelpers(org.springframework.context.ConfigurableApplicationContext context) {
		TokenHelper helper = new TokenHelper();
		ReflectionTestUtils.setField(helper, "issuerURI", "http://iam.local/auth/realms/");
		ReflectionTestUtils.setField(helper, "issuerInternalURI", "http://iam.local/auth/realms/");
		ReflectionTestUtils.setField(helper, "realmMap", Map.of("partner", "mosip", "admin", "mosip"));
		ReflectionTestUtils.setField(helper, "tokenPath", "/protocol/openid-connect/token");
		ReflectionTestUtils.setField(helper, "mapper", new ObjectMapper());
		context.getBeanFactory().registerSingleton("tokenHelper", helper);
		context.getBeanFactory().registerSingleton("tokenValidationHelper", Mockito.mock(TokenValidationHelper.class));
	}

	/**
	 * The adapter beans PMS's template uses, and admin's template as the adapter's BeanConfig builds
	 * it. Deliberately not annotated, so that no component scan of this package picks it up.
	 */
	static class AdapterBeans {

		@Bean
		RestTemplate plainRestTemplate() {
			return new RestTemplate();
		}

		@Bean
		WebClient plainWebClient() {
			return WebClient.create();
		}

		@Bean
		RestTemplate selfTokenRestTemplate(Environment environment,
				@Qualifier("plainRestTemplate") RestTemplate plainRestTemplate, TokenHelper tokenHelper,
				TokenValidationHelper tokenValidationHelper) {
			RestTemplate restTemplate = new RestTemplate();
			restTemplate.setInterceptors(List.of(new SelfTokenRestInterceptor(environment, plainRestTemplate,
					new TokenHolder<>(), tokenHelper, tokenValidationHelper,
					environment.getProperty("spring.application.name", "admin-service"))));
			return restTemplate;
		}
	}
}
