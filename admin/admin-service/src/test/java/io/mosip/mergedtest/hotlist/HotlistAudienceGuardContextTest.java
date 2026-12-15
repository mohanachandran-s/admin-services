package io.mosip.mergedtest.hotlist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;
import io.mosip.mergedadmin.security.AdminAudienceCapture;
import io.mosip.mergedadmin.security.ModuleAudienceGuardConfig;
import io.mosip.mergedadmin.security.ModuleAudienceGuardFilter;

/**
 * HOTLIST-INTO-ADMIN batch D (B1, F2, user decision "Hotlist rule"), PMS off: with hotlist on, the module audience
 * guard lets a hotlist-audience token reach {@code /v1/hotlist} only, and keeps an admin-only token off it. The
 * principals are the adapter's {@link AuthUserDetails} with a JWT payload, as in production.
 * <p>
 * JUnit 4 like its base class {@link HotlistContextTestSupport} (its {@code @RunWith} would otherwise make the
 * vintage engine report a class without tests).
 */
public class HotlistAudienceGuardContextTest extends HotlistContextTestSupport {

	private static final String HOTLIST_CLIENT = "mosip-hotlist-client";

	private static final String ADMIN_CLIENT = "mosip-admin-client";

	@Autowired
	private ApplicationContext context;

	@Autowired
	private Environment environment;

	@Autowired
	private MockMvc mockMvc;

	@Test
	public void oneModuleGuardIsRegisteredWithTheHotlistRule() {
		assertFalse(context.containsBean("pmsAudienceGuardFilter"));
		FilterRegistrationBean<?> registration = context.getBean(ModuleAudienceGuardConfig.FILTER_BEAN,
				FilterRegistrationBean.class);
		assertSame(ModuleAudienceGuardFilter.class, registration.getFilter().getClass());
		assertEquals(1, ((ModuleAudienceGuardFilter) registration.getFilter()).getRules().size());
		assertEquals("mosip-regproc-client,mosip-prereg-client,mosip-admin-client",
				environment.getProperty(AdminAudienceCapture.ADMIN_AUDIENCE));
		assertEquals("mosip-regproc-client,mosip-prereg-client,mosip-admin-client," + HOTLIST_CLIENT,
				environment.getProperty("auth.server.admin.allowed.audience.admin-service"));
	}

	@Test
	public void hotlistTokenGets200OnHotlist() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(HOTLIST_CLIENT))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.response.status").value("UNBLOCKED"));
	}

	@Test
	public void hotlistTokenGets401OnAdminAndMasterdata() throws Exception {
		for (String path : new String[] { "/v1/admin/packetstatusupdate", "/v1/masterdata/languages",
				"/v1/admin/masterdata/languages" }) {
			mockMvc.perform(get(path).with(authentication(as(HOTLIST_CLIENT)))).andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.errors[0].errorCode").value("KER-ATH-401"))
					.andExpect(jsonPath("$.errors[0].message").value("Authentication Failed"));
		}
	}

	@Test
	public void adminOnlyTokenGets401OnHotlist() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(ADMIN_CLIENT))))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errors[0].errorCode").value("KER-ATH-401"));
	}

	/** The adapter's principal: its verified token decides the audience. */
	private static Authentication as(String audience) {
		String token = base64("{\"alg\":\"RS256\"}") + "." + base64("{\"sub\":\"user\",\"aud\":\"" + audience + "\"}")
				+ ".signature";
		MosipUserDto user = new MosipUserDto();
		user.setUserId("user");
		user.setRole("HOTLIST_ADMIN,GLOBAL_ADMIN");
		return new UsernamePasswordAuthenticationToken(new AuthUserDetails(user, token), token,
				AuthorityUtils.createAuthorityList("ROLE_HOTLIST_ADMIN", "ROLE_GLOBAL_ADMIN"));
	}

	private static String base64(String value) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}
}
