package io.mosip.mergedtest.pms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import io.mosip.kernel.authcodeflowproxy.api.controller.LoginController;
import io.mosip.kernel.authcodeflowproxy.api.service.impl.LoginServiceImpl;
import io.mosip.pms.config.PmsLoginContextConfig;
import io.mosip.pms.config.PmsLoginHandlerMapping;
import io.mosip.mergedadmin.web.ApiPathPrefixConfig;
import io.mosip.pms.config.PmsApiPathConfig;
import io.mosip.pms.config.PmsJacksonConfig;
import io.mosip.pms.config.AuthRestTemplateConfig;

/**
 * PMS-INTO-ADMIN batch 15 (DESIGN ADR-PMS-1, risk C2): the PMS login is served under
 * {@code /v1/partnermanager} by the kernel LoginController of the {@code pmsLoginContext} child context,
 * with the PMS client (its {@code pms.}-prefixed settings: {@code mosip-pms-client} in the local-stack config) and
 * PMS's {@code authRestTemplate}; admin's login on {@code /v1/admin} keeps admin's client
 * ({@code mosip-admin-client}, the test {@code application.properties}). Context of
 * {@link FullApplicationContextWithPmsTest}, shared with {@link PmsUnmappedPathTest} through the same
 * configuration.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
public class PmsLoginRoutingTest {

	private static final String PMS_CLIENT = "client_id=mosip-pms-client";

	private static final String ADMIN_CLIENT = "client_id=mosip-admin-client";

	private static final String REDIRECT = Base64.getUrlEncoder()
			.encodeToString("http://localhost".getBytes(StandardCharsets.UTF_8));

	@Autowired
	private ConfigurableApplicationContext context;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping requestMappingHandlerMapping;

	@Autowired
	private PmsLoginHandlerMapping pmsLoginHandlerMapping;

	@Autowired
	private PmsLoginContextConfig.PmsLoginContext pmsLoginContext;

	private MockMvc mockMvc;

	@Before
	public void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
	}

	@Test
	public void pmsLoginRedirectsToKeycloakWithThePmsClient() throws Exception {
		String location = loginLocation(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX);
		assertTrue(location, location.contains(PMS_CLIENT));
		assertFalse(location, location.contains(ADMIN_CLIENT));
		assertTrue(location, location.contains("/v1/partnermanager/login-redirect/"));
	}

	@Test
	public void adminLoginKeepsTheAdminClient() throws Exception {
		String location = loginLocation(ApiPathPrefixConfig.ADMIN_PREFIX);
		assertTrue(location, location.contains(ADMIN_CLIENT));
		assertFalse(location, location.contains(PMS_CLIENT));
	}

	@Test
	public void pmsLoginWithoutStateAnswersAsStandalonePms() throws Exception {
		// golden evidence/golden/pms/login-pm: 200, KER-ACP-010 "state is null or empty"
		mockMvc.perform(get(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX + "/login/" + REDIRECT))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("KER-ACP-010"));
	}

	@Test
	public void adminLoginWithoutStateIsUnchanged() throws Exception {
		// admin's ApiExceptionHandler (scoped to the authcodeflowproxy package) answers admin's login, as before
		mockMvc.perform(get(ApiPathPrefixConfig.ADMIN_PREFIX + "/login/" + REDIRECT))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.errors[0].errorCode").value("KER-MSD-500"));
	}

	@Test
	public void pmsLoginMappingServesTheKernelLoginEndpointsUnderThePartnerPrefixOnly() {
		Set<String> pms = patterns(pmsLoginHandlerMapping);
		assertEquals(Set.of("/v1/partnermanager/login/{redirectURI}", "/v1/partnermanager/login/v2/{redirectURI}",
				"/v1/partnermanager/login-redirect/{redirectURI}", "/v1/partnermanager/logout/user",
				"/v1/partnermanager/authorize/admin/validateToken"), pms);
		Set<String> main = patterns(requestMappingHandlerMapping);
		assertTrue(main.contains("/v1/admin/login/{redirectURI}"));
		assertTrue(main.stream().noneMatch(pattern -> pattern.startsWith("/v1/partnermanager/login")));
		assertTrue(pmsLoginHandlerMapping.getOrder() < requestMappingHandlerMapping.getOrder());
	}

	@Test
	public void pmsLoginUsesTheChildContextBeansAndThePmsTemplates() {
		ConfigurableApplicationContext child = pmsLoginContext.getContext();
		Object pmsController = pmsLoginHandlerMapping.getHandlerMethods().values().iterator().next().getBean();
		assertSame(child.getBean(LoginController.class), pmsController);
		assertNotSame(context.getBean(LoginController.class), pmsController);

		LoginServiceImpl pmsLogin = child.getBean(LoginServiceImpl.class);
		LoginServiceImpl adminLogin = context.getBean(LoginServiceImpl.class);
		assertNotSame(adminLogin, pmsLogin);
		assertEquals("mosip-pms-client", ReflectionTestUtils.getField(pmsLogin, "clientID"));
		assertEquals("mosip-admin-client", ReflectionTestUtils.getField(adminLogin, "clientID"));
		// token request and validation go through PMS's authRestTemplate, as in standalone PMS
		assertSame(context.getBean(AuthRestTemplateConfig.AUTH_REST_TEMPLATE),
				ReflectionTestUtils.getField(pmsLogin, "restTemplate"));
		assertNotSame(ReflectionTestUtils.getField(adminLogin, "restTemplate"),
				ReflectionTestUtils.getField(pmsLogin, "restTemplate"));
		assertNotNull(ReflectionTestUtils.getField(pmsLogin, "selfTokenRestTemplate"));
		assertSame(context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER),
				ReflectionTestUtils.getField(pmsLogin, "objectMapper"));
		// the child reads the pms.-prefixed settings first; the main environment keeps admin's client
		assertEquals("mosip-pms-client", child.getEnvironment().getProperty("mosip.iam.module.clientid"));
		assertEquals("mosip-admin-client", context.getEnvironment().getProperty("mosip.iam.module.clientid"));
	}

	private String loginLocation(String prefix) throws Exception {
		String state = UUID.randomUUID().toString();
		MvcResult result = mockMvc.perform(get(prefix + "/login/" + REDIRECT).param("state", state))
				.andExpect(status().is3xxRedirection()).andReturn();
		String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
		assertNotNull(location);
		return location;
	}

	private static Set<String> patterns(RequestMappingHandlerMapping mapping) {
		Set<String> patterns = new TreeSet<>();
		for (java.util.Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
			if (LoginController.class.equals(entry.getValue().getBeanType())) {
				patterns.addAll(entry.getKey().getPatternValues());
			}
		}
		return patterns;
	}
}
