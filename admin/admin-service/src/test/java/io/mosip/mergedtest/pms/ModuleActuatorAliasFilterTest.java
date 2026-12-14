package io.mosip.mergedtest.pms;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.mosip.mergedadmin.web.ModuleActuatorAliasFilter;

/**
 * PMS-INTO-ADMIN batch 16 (DESIGN ADR-PMS-4, actuator_exposure and swagger; AC-1/AC-2): with PMS embedded,
 * {@code /v1/partnermanager/actuator/{health,info,prometheus}} answer from admin's actuator (goldens
 * {@code pms/act-*}: 200), every other actuator path under the PMS prefixes answers 404 (decided; golden
 * {@code pms/pol-act-health} was already 404), {@code /v1/partnermanager/swagger-ui.html} redirects to the single
 * Swagger UI with the partner group selected and {@code /v1/partnermanager/v3/api-docs[/g]} serve the PMS groups.
 * Actuator exposure as in the deployment (health, info, prometheus).
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true", "management.endpoints.web.exposure.include=health,info,prometheus",
		"management.defaults.metrics.export.enabled=true", "management.prometheus.metrics.export.enabled=true" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
public class ModuleActuatorAliasFilterTest {

	private static final String PARTNER = "/v1/partnermanager";

	private static final String POLICY = "/v1/policymanager";

	@Autowired
	private ConfigurableApplicationContext context;

	@Autowired
	@Qualifier("pmsActuatorAliasFilter")
	private FilterRegistrationBean<ModuleActuatorAliasFilter> aliasFilter;

	private MockMvc mockMvc;

	private MockMvc withoutFilter;

	@Before
	public void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
				.addFilters(aliasFilter.getFilter()).build();
		withoutFilter = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
	}

	@Test
	public void healthInfoAndPrometheusAnswerFromAdminsActuator() throws Exception {
		for (String endpoint : List.of("health", "info", "prometheus")) {
			mockMvc.perform(get(PARTNER + "/actuator/" + endpoint))
					.andExpect(forwardedUrl("/v1/admin/actuator/" + endpoint));
			withoutFilter.perform(get("/v1/admin/actuator/" + endpoint)).andExpect(status().isOk());
		}
	}

	@Test
	public void healthGroupsAnswerFromAdminsActuator() throws Exception {
		mockMvc.perform(get(PARTNER + "/actuator/health/liveness"))
				.andExpect(forwardedUrl("/v1/admin/actuator/health/liveness"));
	}

	@Test
	public void otherActuatorPathsUnderThePmsPrefixesAnswer404() throws Exception {
		for (String path : List.of(PARTNER + "/actuator", PARTNER + "/actuator/env", PARTNER + "/actuator/beans",
				PARTNER + "/actuator/info/extra", PARTNER + "/actuator/refresh", POLICY + "/actuator/health",
				POLICY + "/actuator/prometheus")) {
			MvcResult result = mockMvc.perform(get(path)).andExpect(status().isNotFound()).andReturn();
			assertNull(path, result.getResponse().getForwardedUrl());
		}
	}

	@Test
	public void onlyGetIsForwarded() throws Exception {
		MvcResult result = mockMvc.perform(post(PARTNER + "/actuator/health")).andReturn();
		assertNull(result.getResponse().getForwardedUrl());
	}

	@Test
	public void partnerSwaggerUiRedirectsToThePartnerGroup() throws Exception {
		mockMvc.perform(get(PARTNER + "/swagger-ui.html")).andExpect(status().isFound())
				.andExpect(redirectedUrl("/v1/admin/swagger-ui/index.html?urls.primaryName=partner"));
	}

	@Test
	public void partnerApiDocsServeThePmsGroups() throws Exception {
		mockMvc.perform(get(PARTNER + "/v3/api-docs")).andExpect(forwardedUrl("/v1/admin/v3/api-docs/partner"));
		mockMvc.perform(get(PARTNER + "/v3/api-docs/partner"))
				.andExpect(forwardedUrl("/v1/admin/v3/api-docs/partner"));
		mockMvc.perform(get(PARTNER + "/v3/api-docs/policy")).andExpect(forwardedUrl("/v1/admin/v3/api-docs/policy"));
		for (String[] group : new String[][] { { "partner", PARTNER }, { "policy", POLICY } }) {
			String body = withoutFilter.perform(get("/v1/admin/v3/api-docs/" + group[0])).andExpect(status().isOk())
					.andReturn().getResponse().getContentAsString();
			assertTrue(group[0], body.contains("\"" + group[1] + "/"));
		}
	}

	@Test
	public void adminPathsAreNotTouched() throws Exception {
		MvcResult result = mockMvc.perform(get("/v1/admin/actuator/health")).andExpect(status().isOk()).andReturn();
		assertNull(result.getResponse().getForwardedUrl());
	}
}
