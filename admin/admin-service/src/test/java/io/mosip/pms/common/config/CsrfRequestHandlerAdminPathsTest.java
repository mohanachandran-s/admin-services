package io.mosip.pms.common.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.Cookie;

import org.junit.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.session.SessionManagementFilter;
import org.springframework.util.ReflectionUtils;

import io.mosip.pms.config.PmsSecurityEnvironmentPostProcessor;

/**
 * FCR1-2: with PMS embedded in admin-service, PMS's CSRF handling follows PMS's own switch and never changes how
 * the adapter handles admin's paths.
 * <ul>
 * <li>CSRF on for admin only: PMS's handling is off; the filter and the session strategy stay the adapter's.</li>
 * <li>CSRF on for both: PMS's handling applies under the PMS prefixes; outside them the adapter's token handler,
 * check and session strategy stay.</li>
 * </ul>
 */
public class CsrfRequestHandlerAdminPathsTest {

	private static final String ADMIN_PATH = "/v1/admin/bulkupload";

	private static final String PMS_PATH = "/v1/partnermanager/partners";

	@Test
	public void adminOnlyPublishesPmsHandlingOff() {
		StandardEnvironment host = applied(Map.of("mosip.security.csrf-enable", "true"), Map.of());
		assertEquals("false", host.getProperty(CsrfRequestHandlerConfig.ENABLED_PROPERTY));
		assertNull(host.getProperty(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY));
		assertNull(host.getProperty(CsrfRequestHandlerConfig.OUTSIDE_PREFIXES_UNCHANGED_PROPERTY));
	}

	@Test
	public void bothOnPublishesThePmsPrefixesAndKeepsAdminsHandling() {
		StandardEnvironment host = applied(Map.of("mosip.security.csrf-enable", "true", "mosip.kernel.csrf_ignore.url", "/x/**"),
				Map.of("mosip.security.csrf-enable", "true"));
		assertTrue(CsrfRequestHandlerConfig.enabled(host));
		assertEquals("/v1/partnermanager,/v1/policymanager", host.getProperty(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY));
		assertEquals("true", host.getProperty(CsrfRequestHandlerConfig.OUTSIDE_PREFIXES_UNCHANGED_PROPERTY));
		assertEquals("/x/**", host.getProperty("mosip.kernel.csrf_ignore.url"));
		assertNull(host.getPropertySources().get(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME)
				.getProperty(PmsSecurityEnvironmentPostProcessor.ROOT_LOGOUT_WITHOUT_CSRF));
	}

	@Test
	public void pmsOnlyAndBothOffWriteNoSwitch() {
		StandardEnvironment pmsOnly = applied(Map.of(), Map.of("mosip.security.csrf-enable", "true"));
		assertNull(pmsOnly.getProperty(CsrfRequestHandlerConfig.ENABLED_PROPERTY));
		assertTrue(CsrfRequestHandlerConfig.enabled(pmsOnly));
		assertNull(pmsOnly.getProperty(CsrfRequestHandlerConfig.OUTSIDE_PREFIXES_UNCHANGED_PROPERTY));
		// both off: the CSRF configuration is not active at all (admin's switch stays off)
		StandardEnvironment bothOff = applied(Map.of(), Map.of());
		assertNull(bothOff.getProperty(CsrfRequestHandlerConfig.ENABLED_PROPERTY));
		assertNull(bothOff.getProperty("mosip.security.csrf-enable"));
	}

	@Test
	public void adminOnlyLeavesTheCsrfFilterAndSessionStrategyAlone() throws Exception {
		StandardEnvironment host = applied(Map.of("mosip.security.csrf-enable", "true"), Map.of());
		CsrfFilter filter = newFilter();
		Object handler = field(CsrfFilter.class, "requestHandler", filter);
		Object matcher = field(CsrfFilter.class, "requireCsrfProtectionMatcher", filter);

		assertSame(filter, CsrfRequestHandlerConfig.csrfXorTokenPostProcessor(host)
				.postProcessBeforeInitialization(filter, "csrfFilter"));
		assertSame(handler, field(CsrfFilter.class, "requestHandler", filter));
		assertSame(matcher, field(CsrfFilter.class, "requireCsrfProtectionMatcher", filter));

		SessionManagementFilter session = newSessionFilter();
		Object strategy = field(SessionManagementFilter.class, "sessionAuthenticationStrategy", session);
		sessionPostProcessor(host).postProcessBeforeInitialization(session, "sessionManagementFilter");
		assertSame(strategy, field(SessionManagementFilter.class, "sessionAuthenticationStrategy", session));

		// the adapter's check: a POST without a token is refused, browser or not
		MockHttpServletResponse post = new MockHttpServletResponse();
		filter.doFilter(new MockHttpServletRequest("POST", ADMIN_PATH), post, new MockFilterChain());
		assertEquals(403, post.getStatus());
	}

	@Test
	public void bothOnKeepsTheAdaptersCheckOnAdminPaths() throws Exception {
		CsrfFilter filter = bothOnFilter();

		MockHttpServletResponse script = new MockHttpServletResponse();
		MockFilterChain scriptChain = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("POST", ADMIN_PATH), script, scriptChain);
		assertEquals("no browser header is still checked on admin paths", 403, script.getStatus());
		assertNull(scriptChain.getRequest());

		MockHttpServletResponse get = new MockHttpServletResponse();
		filter.doFilter(browser("GET", ADMIN_PATH), get, new MockFilterChain());
		assertNull(get.getHeader("X-XSRF-TOKEN"));
	}

	@Test
	public void bothOnKeepsPmsHandlingOnPmsPaths() throws Exception {
		CsrfFilter filter = bothOnFilter();

		MockHttpServletResponse script = new MockHttpServletResponse();
		MockFilterChain scriptChain = new MockFilterChain();
		filter.doFilter(new MockHttpServletRequest("POST", PMS_PATH), script, scriptChain);
		assertEquals(200, script.getStatus());
		assertNotNull(scriptChain.getRequest());

		MockHttpServletResponse get = new MockHttpServletResponse();
		filter.doFilter(browser("GET", PMS_PATH), get, new MockFilterChain());
		assertNotNull(get.getHeader("X-XSRF-TOKEN"));

		MockHttpServletResponse post = new MockHttpServletResponse();
		filter.doFilter(browser("POST", PMS_PATH), post, new MockFilterChain());
		assertEquals(403, post.getStatus());
	}

	/**
	 * FCR1R-MINOR-2: on an admin path the adapter's own token handler (the default
	 * {@code XorCsrfTokenRequestAttributeHandler}) decides, so a browser POST that echoes the raw XSRF-TOKEN cookie
	 * value in the X-XSRF-TOKEN header is refused, as in admin-service without PMS.
	 */
	@Test
	public void bothOnRefusesTheRawCookieValueOnAdminPaths() throws Exception {
		CsrfFilter filter = bothOnFilter();

		MockHttpServletResponse post = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(rawCookieEcho(ADMIN_PATH), post, chain);
		assertEquals("the raw cookie value is not a valid XOR token for the adapter", 403, post.getStatus());
		assertNull(chain.getRequest());
	}

	/** FCR1R-MINOR-2: on a PMS path the raw cookie value is accepted, as in standalone PMS. */
	@Test
	public void bothOnAcceptsTheRawCookieValueOnPmsPaths() throws Exception {
		CsrfFilter filter = bothOnFilter();

		MockHttpServletResponse post = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(rawCookieEcho(PMS_PATH), post, chain);
		assertEquals(200, post.getStatus());
		assertNotNull("the raw cookie value passes PMS's CSRF check", chain.getRequest());
	}

	@Test
	public void bothOnKeepsTheAdaptersSessionStrategyOutsideThePmsPaths() {
		StandardEnvironment host = applied(Map.of("mosip.security.csrf-enable", "true"),
				Map.of("mosip.security.csrf-enable", "true"));
		List<String> calls = new ArrayList<>();
		SessionManagementFilter session = newSessionFilter();
		ReflectionUtils.setField(accessible(SessionManagementFilter.class, "sessionAuthenticationStrategy"), session,
				(SessionAuthenticationStrategy) (authentication, request, response) -> calls.add(request.getRequestURI()));

		sessionPostProcessor(host).postProcessBeforeInitialization(session, "sessionManagementFilter");
		SessionAuthenticationStrategy strategy = (SessionAuthenticationStrategy) field(SessionManagementFilter.class,
				"sessionAuthenticationStrategy", session);
		TestingAuthenticationToken user = new TestingAuthenticationToken("user", "n/a");
		strategy.onAuthentication(user, new MockHttpServletRequest("GET", ADMIN_PATH), new MockHttpServletResponse());
		strategy.onAuthentication(user, new MockHttpServletRequest("GET", PMS_PATH), new MockHttpServletResponse());

		assertEquals(List.of(ADMIN_PATH), calls);
	}

	@Test
	public void withoutAnEnvironmentTheSessionStrategyIsReplacedEverywhereAsBefore() {
		List<String> calls = new ArrayList<>();
		SessionManagementFilter session = newSessionFilter();
		ReflectionUtils.setField(accessible(SessionManagementFilter.class, "sessionAuthenticationStrategy"), session,
				(SessionAuthenticationStrategy) (authentication, request, response) -> calls.add(request.getRequestURI()));
		CsrfRequestHandlerConfig.statelessSessionStrategyPostProcessor().postProcessBeforeInitialization(session, "s");
		((SessionAuthenticationStrategy) field(SessionManagementFilter.class, "sessionAuthenticationStrategy", session))
				.onAuthentication(new TestingAuthenticationToken("user", "n/a"),
						new MockHttpServletRequest("GET", ADMIN_PATH), new MockHttpServletResponse());
		assertTrue(calls.isEmpty());
		assertFalse(CsrfRequestHandlerConfig.outsidePrefixesUnchanged(new StandardEnvironment()));
	}

	private static CsrfFilter bothOnFilter() {
		StandardEnvironment host = applied(Map.of("mosip.security.csrf-enable", "true"),
				Map.of("mosip.security.csrf-enable", "true"));
		return (CsrfFilter) CsrfRequestHandlerConfig.csrfXorTokenPostProcessor(host)
				.postProcessBeforeInitialization(newFilter(), "csrfFilter");
	}

	private static BeanPostProcessor sessionPostProcessor(StandardEnvironment environment) {
		CsrfRequestHandlerConfig.StatelessSessionStrategyPostProcessor postProcessor = (CsrfRequestHandlerConfig.StatelessSessionStrategyPostProcessor) CsrfRequestHandlerConfig
				.statelessSessionStrategyPostProcessor();
		postProcessor.setEnvironment(environment);
		return postProcessor;
	}

	private static StandardEnvironment applied(Map<String, Object> admin, Map<String, Object> pms) {
		StandardEnvironment host = environment(admin);
		PmsSecurityEnvironmentPostProcessor.apply(host, environment(pms));
		return host;
	}

	private static StandardEnvironment environment(Map<String, Object> properties) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
		return environment;
	}

	private static CsrfFilter newFilter() {
		return new CsrfFilter(CookieCsrfTokenRepository.withHttpOnlyFalse());
	}

	private static SessionManagementFilter newSessionFilter() {
		return new SessionManagementFilter(new HttpSessionSecurityContextRepository());
	}

	private static MockHttpServletRequest browser(String method, String uri) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
		request.addHeader("Origin", "http://localhost:4200");
		return request;
	}

	/** A browser POST that sends the XSRF-TOKEN cookie and the same raw value in the X-XSRF-TOKEN header. */
	private static MockHttpServletRequest rawCookieEcho(String uri) {
		String raw = "5d0f6b1e-3a4c-4f2b-9c1d-7e8a9b0c1d2e";
		MockHttpServletRequest request = browser("POST", uri);
		request.setCookies(new Cookie("XSRF-TOKEN", raw));
		request.addHeader("X-XSRF-TOKEN", raw);
		return request;
	}

	private static Field accessible(Class<?> type, String name) {
		Field field = ReflectionUtils.findField(type, name);
		ReflectionUtils.makeAccessible(field);
		return field;
	}

	private static Object field(Class<?> type, String name, Object target) {
		return ReflectionUtils.getField(accessible(type, name), target);
	}
}
