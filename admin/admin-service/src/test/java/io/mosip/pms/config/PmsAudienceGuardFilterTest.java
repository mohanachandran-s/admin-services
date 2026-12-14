package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import jakarta.servlet.http.Cookie;

import org.junit.After;
import org.junit.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.util.ContentCachingRequestWrapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;
import io.mosip.kernel.core.exception.ServiceError;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.pms.policy.errorMessages.ApiExceptionHandler;

/**
 * PMS-INTO-ADMIN batch 13 (AC-4, AC-8): {@link PmsAudienceGuardFilter} lets each path accept only
 * its own service's audiences and answers a foreign token as the kernel auth adapter does.
 * <p>
 * The expected bodies are the golden responses of the standalone services
 * ({@code evidence/golden/{admin,pms}/401f-*}, {@code 403-pol-groups}), with only the time masked.
 * </p>
 */
public class PmsAudienceGuardFilterTest {

	/** Golden 401 body of standalone admin and PMS for another stack's token (401f-*), time masked. */
	private static final String GOLDEN_401 = "{\"id\":null,\"version\":null,\"responsetime\":\"<time>\",\"metadata\":null,"
			+ "\"response\":null,\"errors\":[{\"errorCode\":\"KER-ATH-401\",\"message\":\"Authentication Failed\"}]}";

	/** Golden 403 body of standalone PMS for a wrong role (403-pol-groups), time masked. */
	private static final String GOLDEN_403 = "{\"id\":null,\"version\":null,\"responsetime\":\"<time>\",\"metadata\":null,"
			+ "\"response\":null,\"errors\":[{\"errorCode\":\"KER-ATH-403\",\"message\":\"Forbidden\"}]}";

	private static final String TIME = "\"responsetime\":\"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z\"";

	private static final String PMS_CLIENT = "mosip-pms-client";

	private static final String ADMIN_CLIENT = "mosip-admin-client";

	private final PmsAudienceGuardFilter filter = new PmsAudienceGuardFilter(
			List.of("/v1/partnermanager", "/v1/policymanager"),
			new PmsAudienceGuardFilter.AudienceRule(true, List.of(PMS_CLIENT, "mosip-ida-client")),
			new PmsAudienceGuardFilter.AudienceRule(true, List.of(ADMIN_CLIENT, "mosip-regproc-client")));

	@After
	public void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	public void pmsPathAcceptsPmsAudience() throws Exception {
		authenticate();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request("/v1/partnermanager/partners", token("[\"" + PMS_CLIENT + "\"]", null)),
				new MockHttpServletResponse(), chain);

		assertNotNull(chain.getRequest());
	}

	@Test
	public void pmsPathRejectsAdminTokenWithAdapterBody() throws Exception {
		authenticate();
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request("/v1/partnermanager/partners", token("[\"" + ADMIN_CLIENT + "\"]", ADMIN_CLIENT)),
				response, chain);

		assertNull("a foreign token must not reach PMS", chain.getRequest());
		assertGolden401(response);
	}

	@Test
	public void policyPathRejectsAdminToken() throws Exception {
		authenticate();
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request("/v1/policymanager/policies/group/all", token("\"" + ADMIN_CLIENT + "\"", null)),
				response, new MockFilterChain());

		assertGolden401(response);
	}

	@Test
	public void adminPathRejectsPmsToken() throws Exception {
		authenticate();
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request("/v1/admin/roles", token("[\"" + PMS_CLIENT + "\"]", PMS_CLIENT)), response, chain);

		assertNull(chain.getRequest());
		assertGolden401(response);
	}

	@Test
	public void masterdataPathAcceptsAdminAudience() throws Exception {
		authenticate();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request("/v1/masterdata/languages", token("[\"account\",\"" + ADMIN_CLIENT + "\"]", null)),
				new MockHttpServletResponse(), chain);

		assertNotNull(chain.getRequest());
	}

	@Test
	public void azpIsCheckedWhenNoAudienceMatches() throws Exception {
		authenticate();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request("/v1/partnermanager", token("[\"account\"]", PMS_CLIENT)),
				new MockHttpServletResponse(), chain);

		assertNotNull(chain.getRequest());
	}

	@Test
	public void prefixMustBeAWholeSegment() throws Exception {
		authenticate();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request("/v1/partnermanagerx/a", token("[\"" + ADMIN_CLIENT + "\"]", null)),
				new MockHttpServletResponse(), chain);

		assertNotNull("not a PMS path: admin's audiences apply", chain.getRequest());
	}

	@Test
	public void unauthenticatedRequestPassesUnchanged() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request("/v1/partnermanager/login/x", token("[\"" + ADMIN_CLIENT + "\"]", null)), response,
				chain);

		assertNotNull(chain.getRequest());
		assertEquals(200, response.getStatus());
	}

	@Test
	public void anonymousOrUnauthenticatedAuthenticationPasses() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymous",
				AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		MockFilterChain anonymous = new MockFilterChain();
		filter.doFilter(request("/v1/partnermanager/partners", null), new MockHttpServletResponse(), anonymous);
		assertNotNull(anonymous.getRequest());

		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("u", "p"));
		MockFilterChain unauthenticated = new MockFilterChain();
		filter.doFilter(request("/v1/partnermanager/partners", null), new MockHttpServletResponse(), unauthenticated);
		assertNotNull(unauthenticated.getRequest());
	}

	@Test
	public void missingOrUnreadableTokenIsRejected() throws Exception {
		authenticate();
		for (String token : new String[] { null, "", "no-dots", "a.%%%.c", "a." + base64("not json") + ".c" }) {
			MockHttpServletResponse response = new MockHttpServletResponse();
			filter.doFilter(request("/v1/partnermanager/partners", token), response, new MockFilterChain());
			assertGolden401(response);
		}
		MockHttpServletRequest otherCookie = new MockHttpServletRequest("GET", "/v1/admin/roles");
		otherCookie.setCookies(new Cookie("XSRF-TOKEN", "x"));
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(otherCookie, response, new MockFilterChain());
		assertGolden401(response);
	}

	@Test
	public void tokenWithoutAudienceOrAzpIsRejected() throws Exception {
		authenticate();
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request("/v1/admin/roles", "a." + base64("{\"aud\":5}") + ".c"), response,
				new MockFilterChain());

		assertGolden401(response);
	}

	@Test
	public void audienceNotCheckedWhenValidationIsOff() throws Exception {
		authenticate();
		PmsAudienceGuardFilter noCheck = new PmsAudienceGuardFilter(List.of("/v1/partnermanager"),
				new PmsAudienceGuardFilter.AudienceRule(false, List.of()),
				new PmsAudienceGuardFilter.AudienceRule(true, List.of(ADMIN_CLIENT)));
		MockFilterChain chain = new MockFilterChain();

		noCheck.doFilter(request("/v1/partnermanager/partners", token("[\"" + ADMIN_CLIENT + "\"]", null)),
				new MockHttpServletResponse(), chain);

		assertNotNull(chain.getRequest());
	}

	@Test
	public void cachedRequestBodyGivesIdAndVersionAsInTheAdapter() throws Exception {
		authenticate();
		MockHttpServletRequest raw = request("/v1/partnermanager/partners", token("[\"" + ADMIN_CLIENT + "\"]", null));
		raw.setMethod("POST");
		raw.setContent("{\"id\":\"mosip.partner.x\",\"version\":\"1.0\"}".getBytes(StandardCharsets.UTF_8));
		ContentCachingRequestWrapper cached = new ContentCachingRequestWrapper(raw, 1024);
		cached.getInputStream().readAllBytes();
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(cached, response, new MockFilterChain());

		assertEquals(401, response.getStatus());
		assertTrue(response.getContentAsString().startsWith("{\"id\":\"mosip.partner.x\",\"version\":\"1.0\","));
	}

	@Test
	public void emptyCachedRequestBodyLeavesIdNull() throws Exception {
		authenticate();
		MockHttpServletRequest raw = request("/v1/partnermanager/partners", token("[\"" + ADMIN_CLIENT + "\"]", null));
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(new ContentCachingRequestWrapper(raw, 1024), response, new MockFilterChain());

		assertGolden401(response);
	}

	/**
	 * A wrong role is not the guard's business: a PMS-audience token passes it, and PMS's own advice
	 * answers the role failure with the PMS golden 403.
	 */
	@Test
	public void wrongRoleWithPmsAudienceReachesPmsAndGetsPmsGolden403() throws Exception {
		authenticate();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request("/v1/policymanager/policies/group/all", token("[\"" + PMS_CLIENT + "\"]", null)),
				new MockHttpServletResponse(), chain);
		assertNotNull(chain.getRequest());

		ResponseEntity<ResponseWrapper<ServiceError>> answer = new ApiExceptionHandler().onAccessDeniedException(
				new MockHttpServletRequest("GET", "/v1/policymanager/policies/group/all"),
				new AccessDeniedException("Access Denied"));

		assertEquals(403, answer.getStatusCode().value());
		assertEquals(GOLDEN_403, mask(mapper().writeValueAsString(answer.getBody())));
	}

	/**
	 * Security review F1: a client sends a forged, unsigned PMS-audience token in a cookie placed before the token
	 * the adapter verifies (an admin-audience one). The guard must judge the verified token, so PMS stays closed.
	 */
	@Test
	public void forgedCookieBeforeTheVerifiedTokenIsIgnoredOnPmsPaths() throws Exception {
		String forged = base64("{\"alg\":\"none\"}") + "." + base64("{\"aud\":\"" + PMS_CLIENT + "\"}") + ".x";
		String verifiedAdmin = token("[\"" + ADMIN_CLIENT + "\"]", ADMIN_CLIENT);
		for (Cookie[] cookies : new Cookie[][] {
				{ new Cookie("Authorization", forged), new Cookie("Authorization", verifiedAdmin) },
				{ new Cookie("xAuthorization", forged), new Cookie("Authorization", verifiedAdmin) },
				{ new Cookie("Authorization", verifiedAdmin), new Cookie("Authorization0", forged) } }) {
			authenticateAs(verifiedAdmin);
			MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/policymanager/policies");
			request.setCookies(cookies);
			MockHttpServletResponse response = new MockHttpServletResponse();
			MockFilterChain chain = new MockFilterChain();

			filter.doFilter(request, response, chain);

			assertNull("an unverified cookie must not open PMS: " + cookies[0].getName(), chain.getRequest());
			assertGolden401(response);
		}
	}

	/** The reverse of F1: a forged admin-audience cookie must not let a verified PMS token onto admin paths. */
	@Test
	public void forgedCookieBeforeTheVerifiedTokenIsIgnoredOnAdminPaths() throws Exception {
		String forged = base64("{\"alg\":\"none\"}") + "." + base64("{\"aud\":\"" + ADMIN_CLIENT + "\"}") + ".x";
		String verifiedPms = token("[\"" + PMS_CLIENT + "\"]", PMS_CLIENT);
		authenticateAs(verifiedPms);
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/masterdata/languages");
		request.setCookies(new Cookie("Authorization", forged), new Cookie("Authorization", verifiedPms));
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, response, chain);

		assertNull(chain.getRequest());
		assertGolden401(response);
	}

	/** The verified token decides even when the request has no cookie at all (e.g. a bearer header). */
	@Test
	public void verifiedTokenDecidesWithoutAnyCookie() throws Exception {
		authenticateAs(token("[\"" + PMS_CLIENT + "\"]", null));
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(new MockHttpServletRequest("GET", "/v1/partnermanager/partners"), new MockHttpServletResponse(),
				chain);

		assertNotNull(chain.getRequest());
	}

	/** The adapter's own principal type ({@code AuthHandler#retrieveUser}) is read the same way. */
	@Test
	public void adaptersOpenIdBridgePrincipalIsRead() throws Exception {
		io.mosip.kernel.openid.bridge.model.MosipUserDto user = new io.mosip.kernel.openid.bridge.model.MosipUserDto();
		user.setUserId("user");
		user.setRole("PARTNER_ADMIN");
		String pmsToken = token("[\"" + PMS_CLIENT + "\"]", null);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
				new io.mosip.kernel.openid.bridge.model.AuthUserDetails(user, pmsToken), pmsToken,
				AuthorityUtils.createAuthorityList("PARTNER_ADMIN")));
		MockFilterChain pms = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("GET", "/v1/partnermanager/partners"), new MockHttpServletResponse(),
				pms);
		assertNotNull(pms.getRequest());

		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(new MockHttpServletRequest("GET", "/v1/admin/roles"), response, new MockFilterChain());
		assertGolden401(response);
	}

	/** An authentication whose principal is not the adapter's carries no verified token: rejected. */
	@Test
	public void principalWithoutAVerifiedTokenIsRejected() throws Exception {
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("user", "token",
				AuthorityUtils.createAuthorityList("PARTNER_ADMIN")));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/partnermanager/partners");
		request.setCookies(new Cookie("Authorization", token("[\"" + PMS_CLIENT + "\"]", null)));
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, response, chain);

		assertNull(chain.getRequest());
		assertGolden401(response);
	}

	/**
	 * Security review F2: Spring routes {@code /v1/%70olicymanager/...} to the policy controllers, so the guard must
	 * apply PMS's audiences to it, and admin's to an encoded admin path.
	 */
	@Test
	public void encodedPrefixesAreJudgedByTheModuleTheyReach() throws Exception {
		for (String path : new String[] { "/v1/%70olicymanager/policies", "/v1/%70artnermanager/partners",
				"/v1/partner%6Danager/partners", "/v1/policymanager;x=1/policies", "//v1/partnermanager/partners" }) {
			authenticate();
			MockHttpServletResponse response = new MockHttpServletResponse();
			MockFilterChain chain = new MockFilterChain();
			filter.doFilter(request(path, token("[\"" + ADMIN_CLIENT + "\"]", null)), response, chain);
			assertNull("admin token on " + path, chain.getRequest());
			assertGolden401(response);
		}
		authenticate();
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request("/v1/%61dmin/roles", token("[\"" + PMS_CLIENT + "\"]", null)), response, chain);
		assertNull("PMS token on an encoded admin path", chain.getRequest());
		assertGolden401(response);

		authenticate();
		MockFilterChain pms = new MockFilterChain();
		filter.doFilter(request("/v1/%70olicymanager/policies", token("[\"" + PMS_CLIENT + "\"]", null)),
				new MockHttpServletResponse(), pms);
		assertNotNull("PMS token on an encoded PMS path", pms.getRequest());
	}

	private static void assertGolden401(MockHttpServletResponse response) throws Exception {
		assertEquals(401, response.getStatus());
		assertEquals("application/json;charset=UTF-8", response.getContentType());
		String body = response.getContentAsString();
		assertTrue(body, body.matches(".*" + TIME + ".*"));
		assertEquals(GOLDEN_401, mask(body));
	}

	private static String mask(String body) {
		return body.replaceAll(TIME, "\"responsetime\":\"<time>\"");
	}

	private static ObjectMapper mapper() {
		return JsonMapper.builder().addModule(new JavaTimeModule()).build();
	}

	/** An authenticated request; {@link #request} then puts its token in the principal, as the adapter does. */
	private static void authenticate() {
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("user", "token",
				AuthorityUtils.createAuthorityList("PARTNER_ADMIN")));
	}

	/**
	 * A request sending {@code token} as the {@code Authorization} cookie. When the request is authenticated
	 * ({@link #authenticate()}), the token is also the one the adapter verified: the token of the
	 * {@link AuthUserDetails} principal it puts in the security context.
	 */
	private static MockHttpServletRequest request(String uri, String token) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
		if (token != null) {
			request.setCookies(new Cookie("Authorization", token));
			Authentication current = SecurityContextHolder.getContext().getAuthentication();
			if (current instanceof UsernamePasswordAuthenticationToken && current.isAuthenticated()) {
				authenticateAs(token);
			}
		}
		return request;
	}

	/** Authenticated with {@code token} as the adapter's verified token. */
	private static void authenticateAs(String token) {
		MosipUserDto user = new MosipUserDto();
		user.setUserId("user");
		user.setRole("PARTNER_ADMIN");
		AuthUserDetails principal = new AuthUserDetails(user, token);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, token,
				AuthorityUtils.createAuthorityList("PARTNER_ADMIN")));
	}

	private static String token(String aud, String azp) {
		String payload = "{\"sub\":\"user\",\"aud\":" + aud + (azp == null ? "" : ",\"azp\":\"" + azp + "\"") + "}";
		return base64("{\"alg\":\"RS256\"}") + "." + base64(payload) + ".signature";
	}

	private static String base64(String value) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}
}
