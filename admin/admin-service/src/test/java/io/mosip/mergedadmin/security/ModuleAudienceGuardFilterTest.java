package io.mosip.mergedadmin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;

/**
 * HOTLIST-INTO-ADMIN batch D (DESIGN section 4a.3, B1, N3): each path accepts only the audiences of the module that
 * owns it; without module rules the filter is a pass-through.
 */
class ModuleAudienceGuardFilterTest {

	private static final String GOLDEN_401 = "{\"id\":null,\"version\":null,\"responsetime\":\"<time>\",\"metadata\":null,"
			+ "\"response\":null,\"errors\":[{\"errorCode\":\"KER-ATH-401\",\"message\":\"Authentication Failed\"}]}";

	private static final String TIME = "\"responsetime\":\"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z\"";

	private static final String ADMIN_CLIENT = "mosip-admin-client";

	private static final String HOTLIST_CLIENT = "mosip-hotlist-client";

	private static final String PMS_CLIENT = "mosip-pms-client";

	private final ModuleAudienceGuardFilter filter = new ModuleAudienceGuardFilter(List.of(
			new ModuleAudiencePathRule(List.of("/v1/hotlist"), AudienceCheck.of(true, List.of(HOTLIST_CLIENT))),
			new ModuleAudiencePathRule(List.of("/v1/partnermanager", "/v1/policymanager"),
					AudienceCheck.of(true, List.of(PMS_CLIENT)))),
			AudienceCheck.of(true, List.of(ADMIN_CLIENT)));

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	/** N3: without module rules nothing is read and every request passes. */
	@Test
	void noRulesPassThroughWithoutPrincipal() throws Exception {
		SecurityContext context = mock(SecurityContext.class);
		SecurityContextHolder.setContext(context);
		ModuleAudienceGuardFilter none = new ModuleAudienceGuardFilter(List.of(), AudienceCheck.of(true, List.of()));
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = new MockHttpServletResponse();

		none.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/status/UIN/1"), response, chain);

		assertNotNull(chain.getRequest());
		assertEquals(200, response.getStatus());
		verifyNoInteractions(context);
	}

	@Test
	void hotlistTokenReachesHotlistOnly() throws Exception {
		String hotlist = token("[\"" + HOTLIST_CLIENT + "\"]", null);
		assertPasses("/v1/hotlist/status/UIN/1", hotlist);
		assertPasses("/v1/hotlist", hotlist);
		for (String path : new String[] { "/v1/admin/roles", "/v1/masterdata/languages", "/v1/partnermanager/partners",
				"/v1/policymanager/policies", "/v1/hotlistx/status" }) {
			assertRejected(path, hotlist);
		}
	}

	@Test
	void adminTokenIsRejectedOnHotlist() throws Exception {
		String admin = token("\"" + ADMIN_CLIENT + "\"", ADMIN_CLIENT);
		assertPasses("/v1/admin/roles", admin);
		assertPasses("/v1/masterdata/languages", admin);
		assertRejected("/v1/hotlist/block", admin);
		assertRejected("/v1/%68otlist/block", admin);
	}

	@Test
	void azpIsCheckedAndPmsKeepsItsRule() throws Exception {
		assertPasses("/v1/hotlist/unblock", token("[\"account\"]", HOTLIST_CLIENT));
		assertPasses("/v1/policymanager/policies", token("[\"" + PMS_CLIENT + "\"]", null));
		assertRejected("/v1/hotlist/unblock", token("[\"" + PMS_CLIENT + "\"]", null));
	}

	@Test
	void longestPrefixWins() throws Exception {
		ModuleAudienceGuardFilter nested = new ModuleAudienceGuardFilter(List.of(
				new ModuleAudiencePathRule(List.of("/v1"), AudienceCheck.of(true, List.of("outer"))),
				new ModuleAudiencePathRule(List.of("/v1/hotlist"), AudienceCheck.of(true, List.of(HOTLIST_CLIENT)))),
				AudienceCheck.of(true, List.of(ADMIN_CLIENT)));
		authenticateAs(token("[\"" + HOTLIST_CLIENT + "\"]", null));
		MockFilterChain chain = new MockFilterChain();
		nested.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/block"), new MockHttpServletResponse(), chain);
		assertNotNull(chain.getRequest());
		assertEquals(2, nested.getRules().size());
	}

	@Test
	void unauthenticatedRequestOrSwitchOffPasses() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/actuator/health"), new MockHttpServletResponse(),
				chain);
		assertNotNull(chain.getRequest());

		ModuleAudienceGuardFilter off = new ModuleAudienceGuardFilter(
				List.of(new ModuleAudiencePathRule(List.of("/v1/hotlist"), AudienceCheck.of(false, List.of()))),
				AudienceCheck.of(true, List.of(ADMIN_CLIENT)));
		authenticateAs(token("[\"" + ADMIN_CLIENT + "\"]", null));
		MockFilterChain offChain = new MockFilterChain();
		off.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/block"), new MockHttpServletResponse(), offChain);
		assertNotNull(offChain.getRequest());
	}

	@Test
	void principalWithoutAVerifiedTokenIsRejected() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("user", "token",
				AuthorityUtils.createAuthorityList("ROLE_HOTLIST_ADMIN")));
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/status/UIN/1"), response, chain);
		assertNull(chain.getRequest());
		assertGolden401(response);

		authenticateAs("not-a-jwt");
		MockHttpServletResponse unreadable = new MockHttpServletResponse();
		filter.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/status/UIN/1"), unreadable, new MockFilterChain());
		assertGolden401(unreadable);

		authenticateAs("a.%%%.c");
		MockHttpServletResponse undecodable = new MockHttpServletResponse();
		filter.doFilter(new MockHttpServletRequest("GET", "/v1/hotlist/status/UIN/1"), undecodable, new MockFilterChain());
		assertGolden401(undecodable);
	}

	private void assertPasses(String path, String token) throws Exception {
		authenticateAs(token);
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", path), new MockHttpServletResponse(), chain);
		assertNotNull(chain.getRequest(), path);
	}

	private void assertRejected(String path, String token) throws Exception {
		authenticateAs(token);
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(new MockHttpServletRequest("GET", path), response, chain);
		assertNull(chain.getRequest(), path);
		assertGolden401(response);
	}

	private static void assertGolden401(MockHttpServletResponse response) throws Exception {
		assertEquals(401, response.getStatus());
		assertEquals("application/json;charset=UTF-8", response.getContentType());
		String body = response.getContentAsString();
		assertTrue(body.matches(".*" + TIME + ".*"), body);
		assertEquals(GOLDEN_401, body.replaceAll(TIME, "\"responsetime\":\"<time>\""));
	}

	private static void authenticateAs(String token) {
		MosipUserDto user = new MosipUserDto();
		user.setUserId("user");
		user.setRole("HOTLIST_ADMIN");
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
				new AuthUserDetails(user, token), token, AuthorityUtils.createAuthorityList("ROLE_HOTLIST_ADMIN")));
	}

	static String token(String aud, String azp) {
		String payload = "{\"sub\":\"user\",\"aud\":" + aud + (azp == null ? "" : ",\"azp\":\"" + azp + "\"") + "}";
		return base64("{\"alg\":\"RS256\"}") + "." + base64(payload) + ".signature";
	}

	private static String base64(String value) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}
}
