package io.mosip.mergedtest.pms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import jakarta.servlet.Filter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.HttpMethod;

import io.mosip.kernel.core.templatemanager.spi.TemplateManager;
import io.mosip.kernel.core.templatemanager.spi.TemplateManagerBuilder;
import io.mosip.mergedadmin.httpfilter.HttpFilterExclusions;
import io.mosip.mergedadmin.httpfilter.PathExcludingFilter;
import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.pms.config.PmsServiceModuleConfig;
import io.mosip.pms.config.PmsApiPathConfig;
import io.mosip.pms.config.PmsEmbeddedExceptionAdvice;

/**
 * PMS-INTO-ADMIN batch 12: admin's web layer with partner management embedded (the context of
 * {@link FullApplicationContextWithPmsTest}, shared through the same configuration).
 * <ul>
 * <li>An unmapped path under a PMS prefix gets the standalone PMS answer (golden
 * {@code evidence/golden/pms/unmapped-pm} and {@code unmapped-pol}): 404, Spring's problem
 * detail.</li>
 * <li>Admin and masterdata unmapped paths keep their KER-MSD-500 (golden
 * {@code evidence/golden/admin/unmapped-admin}).</li>
 * <li>Admin's request filters leave the PMS prefixes to PMS's own filters.</li>
 * <li>One template builder, the one PMS e-mail uses.</li>
 * </ul>
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
public class PmsUnmappedPathTest {

	@Autowired
	private ConfigurableApplicationContext context;

	@Autowired
	@Qualifier("getReqResFilter")
	private Filter reqResFilter;

	private MockMvc mockMvc;

	@Before
	public void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
	}

	@Test
	public void unmappedPmsPathsGetTheStandalonePmsProblemDetail() throws Exception {
		for (String prefix : List.of(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX,
				PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX)) {
			String path = prefix + "/no-such-path";
			mockMvc.perform(get(path)).andExpect(status().isNotFound())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.title").value("Not Found"))
					.andExpect(jsonPath("$.status").value(404))
					.andExpect(jsonPath("$.detail").value("No static resource " + path.substring(1) + "."))
					.andExpect(jsonPath("$.instance").value(path))
					.andExpect(jsonPath("$.errors").doesNotExist());
		}
	}

	@Test
	public void unmappedAdminAndMasterdataPathsKeepKerMsd500() throws Exception {
		for (String path : List.of("/v1/admin/no-such-path", "/v1/masterdata/no-such-path")) {
			mockMvc.perform(get(path)).andExpect(status().isInternalServerError())
					.andExpect(jsonPath("$.errors[0].errorCode").value("KER-MSD-500"));
		}
	}

	@Test
	public void pmsModulesOwnTheirUnmappedPrefixes() {
		assertEquals(List.of(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX),
				context.getBean("partnerManagerServiceModule", ServiceModule.class).unmappedPathPrefixes());
		assertEquals(List.of(PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX),
				context.getBean("policyManagerServiceModule", ServiceModule.class).unmappedPathPrefixes());
	}

	@Test
	public void withoutThePmsAdviceTheHandlerLeavesTheDefault404() throws Exception {
		StaticListableBeanFactory noAdvice = new StaticListableBeanFactory();
		ServiceModule module = new PmsServiceModuleConfig().partnerManagerServiceModule(
				context.getBean(PmsApiPathConfig.class), noAdvice.getBeanProvider(PmsEmbeddedExceptionAdvice.class));
		String path = PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX + "/no-such-path";
		assertNull(module.unmappedRequestHandler().handle(new MockHttpServletRequest("GET", path),
				new NoResourceFoundException(HttpMethod.GET, path, path.substring(1))));
	}

	@Test
	public void adminFiltersSkipThePmsPrefixes() {
		assertTrue(reqResFilter instanceof PathExcludingFilter);
		HttpFilterExclusions exclusions = context.getBean(HttpFilterExclusions.class);
		assertTrue(exclusions.excludes(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX + "/partners"));
		assertTrue(exclusions.excludes(PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX + "/policies"));
		assertFalse(exclusions.excludes("/v1/admin/packetstatusupdate"));
		assertFalse(exclusions.excludes("/v1/masterdata/zones"));
	}

	@Test
	public void pmsEmailHasExactlyOneTemplateBuilder() {
		assertEquals(1, context.getBeanNamesForType(TemplateManagerBuilder.class).length);
		assertEquals(1, context.getBeanNamesForType(TemplateManager.class).length);
	}
}
