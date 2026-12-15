package io.mosip.mergedadmin.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import io.mosip.hotlist.config.HotlistModuleImportConfig;
import io.mosip.hotlist.config.HotlistServiceModuleConfig;
import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;
import io.mosip.pms.config.PmsApiPathConfig;
import io.mosip.pms.config.PmsAudienceGuardFilter;
import io.mosip.pms.config.PmsModuleImportConfig;
import io.mosip.pms.config.PmsServiceModuleConfig;

/**
 * HOTLIST-INTO-ADMIN batch D (DESIGN section 4a.4, R3-C1..C3, N3): which guard is registered in each module state.
 */
class ModuleAudienceGuardConfigTest {

	private static final String PMS_GUARD = ModuleAudienceGuardConfig.PMS_GUARD + "=true";

	private static final String HOTLIST_GUARD = ModuleAudienceGuardConfig.HOTLIST_GUARD + "=true";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withBean(PmsApiPathConfig.class, () -> new PmsApiPathConfig(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX,
					PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX))
			.withUserConfiguration(PmsServiceModuleConfig.class, HotlistServiceModuleConfig.class,
					ModuleAudienceGuardConfig.class);

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	/** N3: both guards off, no guard configuration and no filter. */
	@Test
	void noGuardWhenBothOff() {
		runner.run(context -> {
			assertThat(context).doesNotHaveBean(ModuleAudienceGuardConfig.class);
			assertThat(context).doesNotHaveBean("pmsAudienceGuardFilter");
			assertThat(context).doesNotHaveBean(ModuleAudienceGuardConfig.FILTER_BEAN);
			assertThat(context).doesNotHaveBean(ModuleAudiencePathRule.class);
			assertEquals(0, guards(context).size());
		});
	}

	/** R3-C3: only the PMS guard on, the registration keeps its name, type and order. */
	@Test
	void pmsOnlyKeepsNameAndType() {
		runner.withPropertyValues(PMS_GUARD).run(context -> {
			assertThat(context).hasSingleBean(ModuleAudienceGuardConfig.class);
			assertThat(context).doesNotHaveBean(ModuleAudienceGuardConfig.FILTER_BEAN);
			FilterRegistrationBean<?> registration = context.getBean("pmsAudienceGuardFilter",
					FilterRegistrationBean.class);
			assertTrue(registration.getFilter() instanceof PmsAudienceGuardFilter);
			assertEquals(-99, registration.getOrder());
			assertEquals(List.of(registration), guards(context));
		});
	}

	/** R3-C3: the hotlist guard on, one module filter holds the PMS and hotlist rules. */
	@Test
	void hotlistOnUsesModuleFilter() {
		runner.withPropertyValues(PMS_GUARD, HOTLIST_GUARD, "spring.security.filter.order=-50").run(context -> {
			assertThat(context).doesNotHaveBean("pmsAudienceGuardFilter");
			FilterRegistrationBean<?> registration = context.getBean(ModuleAudienceGuardConfig.FILTER_BEAN,
					FilterRegistrationBean.class);
			assertSame(ModuleAudienceGuardFilter.class, registration.getFilter().getClass());
			assertEquals(-49, registration.getOrder());
			ModuleAudienceGuardFilter filter = (ModuleAudienceGuardFilter) registration.getFilter();
			assertEquals(2, filter.getRules().size());
			assertTrue(filter.getRules().contains(context.getBean("pmsAudiencePathRule", ModuleAudiencePathRule.class)));
			assertTrue(filter.getRules()
					.contains(context.getBean("hotlistAudiencePathRule", ModuleAudiencePathRule.class)));
			assertEquals(List.of(registration), guards(context));
		});
		runner.withPropertyValues(HOTLIST_GUARD).run(context -> {
			assertThat(context).doesNotHaveBean("pmsAudienceGuardFilter");
			ModuleAudienceGuardFilter filter = (ModuleAudienceGuardFilter) context
					.getBean(ModuleAudienceGuardConfig.FILTER_BEAN, FilterRegistrationBean.class).getFilter();
			assertEquals(List.of(List.of(HotlistServiceModuleConfig.HOTLIST_PREFIX)),
					filter.getRules().stream().map(ModuleAudiencePathRule::pathPrefixes).toList());
		});
	}

	/** R3-C2: with only the keys PMS published, admin's rule still has admin's audience. */
	@Test
	void adminRuleFallsBackToPmsKeys() {
		runner.withPropertyValues(HOTLIST_GUARD, ModuleAudienceGuardConfig.PMS_ADMIN_AUDIENCE + "=mosip-admin-client",
				ModuleAudienceGuardConfig.PMS_ADMIN_AUDIENCE_VALIDATE + "=true",
				"mosip.admin.hotlist.security.hotlist-audience=mosip-hotlist-client").run(context -> {
					ModuleAudienceGuardFilter filter = filter(context);
					assertTrue(passes(filter, "/v1/admin/roles", "mosip-admin-client"));
					assertTrue(!passes(filter, "/v1/admin/roles", "mosip-hotlist-client"));
					assertTrue(passes(filter, "/v1/hotlist/block", "mosip-hotlist-client"));
					assertTrue(!passes(filter, "/v1/hotlist/block", "mosip-admin-client"));
				});
		runner.withPropertyValues(HOTLIST_GUARD, ModuleAudienceGuardConfig.PMS_ADMIN_AUDIENCE + "=stale",
				AdminAudienceCapture.ADMIN_AUDIENCE + "=mosip-admin-client").run(context -> {
					assertTrue(passes(filter(context), "/v1/admin/roles", "mosip-admin-client"));
					assertTrue(!passes(filter(context), "/v1/admin/roles", "stale"));
				});
		runner.withPropertyValues(HOTLIST_GUARD, ModuleAudienceGuardConfig.PMS_ADMIN_AUDIENCE_VALIDATE + "=false")
				.run(context -> assertTrue(passes(filter(context), "/v1/admin/roles", "anyone")));
	}

	/**
	 * R3-C3: nothing in {@code io.mosip.mergedadmin.security} is a scan candidate, so the guard configuration and
	 * filter load only through a module's {@code @Import} (R3-C1), never through admin's component scan.
	 */
	@Test
	void guardClassesAreNotScannedButImportedByBothModules() {
		ClassPathScanningCandidateComponentProvider scan = new ClassPathScanningCandidateComponentProvider(true);
		assertEquals(0, scan.findCandidateComponents(ModuleAudienceGuardConfig.class.getPackageName()).size());
		assertNull(ModuleAudienceGuardConfig.class
				.getAnnotation(org.springframework.context.annotation.Configuration.class));

		for (Class<?> importer : List.of(PmsModuleImportConfig.class, HotlistModuleImportConfig.class)) {
			Import imports = importer.getAnnotation(Import.class);
			assertNotNull(imports, importer.getName());
			assertTrue(Arrays.asList(imports.value()).contains(ModuleAudienceGuardConfig.class), importer.getName());
		}
	}

	private static List<FilterRegistrationBean<?>> guards(ApplicationContext context) {
		return context.getBeansOfType(FilterRegistrationBean.class).values().stream()
				.filter(registration -> registration.getFilter() instanceof ModuleAudienceGuardFilter)
				.<FilterRegistrationBean<?>>map(registration -> registration).toList();
	}

	private static ModuleAudienceGuardFilter filter(ApplicationContext context) {
		return (ModuleAudienceGuardFilter) context
				.getBean(ModuleAudienceGuardConfig.FILTER_BEAN, FilterRegistrationBean.class).getFilter();
	}

	private static boolean passes(ModuleAudienceGuardFilter filter, String path, String audience) throws Exception {
		MosipUserDto user = new MosipUserDto();
		user.setUserId("user");
		String token = ModuleAudienceGuardFilterTest.token("\"" + audience + "\"", null);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
				new AuthUserDetails(user, token), token, AuthorityUtils.createAuthorityList("ROLE_X")));
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", path), new MockHttpServletResponse(), chain);
		return chain.getRequest() != null;
	}
}
