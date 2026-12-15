package io.mosip.mergedtest.hotlist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.sql.DataSource;

import org.junit.Test;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.orm.jpa.EntityManagerFactoryInfo;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.hotlist.config.HotlistDataSourceConfig;
import io.mosip.hotlist.controller.HotlistController;
import io.mosip.hotlist.dto.AuthorizedRolesDto;
import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;
import io.mosip.mergedadmin.module.ServiceModule;
import jakarta.persistence.EntityManagerFactory;

/**
 * The whole application with hotlist embedded (batch B): the module is wired by
 * {@code HotlistModuleImportConfig}, its controllers are served under {@code /v1/hotlist}, it has its own JPA
 * stack and Swagger group, and an unmapped {@code /v1/hotlist} request gets standalone hotlist's answer.
 */
public class FullApplicationContextWithHotlistTest extends HotlistContextTestSupport {

	private static final String HOTLIST_CLIENT = "mosip-hotlist-client";

	private static final String ADMIN_CLIENT = "mosip-admin-client";

	@Autowired
	private ApplicationContext context;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private RequestMappingHandlerMapping requestMappingHandlerMapping;

	@Test
	public void hotlistHasItsOwnJpaStackNextToTheMasterOne() {
		assertEquals(Set.of("masterDataSource", "hotlistDataSource"),
				context.getBeansOfType(DataSource.class).keySet());
		assertEquals(Set.of("masterTxManager", HotlistDataSourceConfig.TRANSACTION_MANAGER),
				context.getBeansOfType(PlatformTransactionManager.class).keySet());
		EntityManagerFactory hotlistEmf = context.getBean(HotlistDataSourceConfig.ENTITY_MANAGER_FACTORY,
				EntityManagerFactory.class);
		assertEquals(HotlistDataSourceConfig.PERSISTENCE_UNIT,
				((EntityManagerFactoryInfo) hotlistEmf).getPersistenceUnitName());
		JpaTransactionManager hotlistTx = context.getBean(HotlistDataSourceConfig.TRANSACTION_MANAGER,
				JpaTransactionManager.class);
		assertSame(hotlistEmf, hotlistTx.getEntityManagerFactory());
		// the interceptor stays inactive (KL-HOTLIST-001)
		assertFalse(hotlistEmf.getProperties().containsKey("hibernate.ejb.interceptor"));
		assertFalse(hotlistEmf.getProperties().containsKey("hibernate.session_factory.interceptor"));
	}

	@Test
	public void hotlistRolesBeanIsRenamedNextToAdminsAuthorizedRoles() {
		assertTrue(context.getBean("hotlistAuthorizedRoles") instanceof AuthorizedRolesDto);
		assertFalse(context.getBean("authorizedRoles") instanceof AuthorizedRolesDto);
		assertEquals(java.util.List.of("HOTLIST_ADMIN"),
				context.getBean("hotlistAuthorizedRoles", AuthorizedRolesDto.class).getGetHotlistStatus());
	}

	@Test
	public void theThreeEndpointsAreServedUnderTheHotlistPrefix() {
		Set<String> hotlistPatterns = new TreeSet<>();
		for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : requestMappingHandlerMapping.getHandlerMethods()
				.entrySet()) {
			if (entry.getValue().getBeanType() == HotlistController.class) {
				hotlistPatterns.addAll(patternsOf(entry.getKey()));
			}
		}
		assertEquals(Set.of("/v1/hotlist/block", "/v1/hotlist/status/{idType}/{id}", "/v1/hotlist/unblock"),
				hotlistPatterns);
		ServiceModule module = context.getBean("hotlistServiceModule", ServiceModule.class);
		assertEquals("/v1/hotlist", module.urlPrefix());
	}

	@Test
	public void statusOfAnUnknownIdIsUnblocked() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(HOTLIST_CLIENT))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.errors").isEmpty())
				.andExpect(jsonPath("$.response.status").value("UNBLOCKED"));
	}

	@Test
	public void unmappedRequestUnderTheHotlistPrefixGetsStandaloneHotlistsAnswer() throws Exception {
		// HotlistExceptionHandler answers Spring's NoResourceFoundException (a ServletException in Spring 6.1, as
		// standalone, and 7.0) in handleExceptionInternal with INVALID_REQUEST, not with the UNKNOWN_ERROR
		// (ADM-HTL-015) of its Exception catch-all: observed by this test, against DESIGN section 2's ADM-HTL-015
		mockMvc.perform(get("/v1/hotlist/no-such-path").with(authentication(as(HOTLIST_CLIENT))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-004"))
				.andExpect(jsonPath("$.errors[0].message").value("Invalid Request"));
	}

	@Test
	public void theHotlistSwaggerGroupDocumentsOnlyHotlistPaths() throws Exception {
		GroupedOpenApi group = context.getBean("hotlistGroupedOpenApi", GroupedOpenApi.class);
		assertEquals("hotlist", group.getGroup());
		String body = mockMvc
				.perform(get("/v1/admin/v3/api-docs/{group}", group.getGroup()).with(authentication(as(ADMIN_CLIENT))))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		Set<String> paths = new TreeSet<>();
		objectMapper.readTree(body).path("paths").fieldNames().forEachRemaining(paths::add);
		assertEquals(Set.of("/v1/hotlist/block", "/v1/hotlist/status/{idType}/{id}", "/v1/hotlist/unblock"), paths);
	}

	@Test
	public void hotlistDocsAndActuatorAliasesForwardToAdmin() throws Exception {
		mockMvc.perform(get("/v1/hotlist/v3/api-docs"))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
						.forwardedUrl("/v1/admin/v3/api-docs/hotlist"));
		mockMvc.perform(get("/v1/hotlist/actuator/health"))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
						.forwardedUrl("/v1/admin/actuator/health"));
	}

	/**
	 * The adapter's principal ({@link AuthUserDetails}) with a JWT payload of the given audience, as the module
	 * audience guard reads it (batch D).
	 */
	private static Authentication as(String audience) {
		String token = base64("{\"alg\":\"RS256\"}") + "." + base64("{\"sub\":\"user\",\"aud\":\"" + audience + "\"}")
				+ ".signature";
		MosipUserDto user = new MosipUserDto();
		user.setUserId("global-admin");
		user.setRole("HOTLIST_ADMIN,GLOBAL_ADMIN");
		return new UsernamePasswordAuthenticationToken(new AuthUserDetails(user, token), token,
				AuthorityUtils.createAuthorityList("ROLE_HOTLIST_ADMIN", "ROLE_GLOBAL_ADMIN"));
	}

	private static String base64(String value) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}

	private static Set<String> patternsOf(RequestMappingInfo info) {
		Set<String> patterns = new HashSet<>();
		if (info.getPathPatternsCondition() != null) {
			patterns.addAll(info.getPathPatternsCondition().getPatternValues());
		}
		if (info.getPatternsCondition() != null) {
			patterns.addAll(info.getPatternsCondition().getPatterns());
		}
		return patterns;
	}
}
