package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.http.Cookie;

import org.junit.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import io.mosip.pms.common.config.CsrfRequestHandlerConfig;

/**
 * PMS-INTO-ADMIN batch 13 (decision Q2): CSRF per path in the merged application, built from the
 * local stack's admin config, which has the PMS settings.
 * <p>
 * {@link PmsSecurityEnvironmentPostProcessor} merges admin's and PMS's values; the CSRF filter is set up as
 * the kernel auth adapter's {@code SecurityConfig} does from that environment (cookie repository,
 * ignore list), then post-processed by PMS's {@link CsrfRequestHandlerConfig} from the same
 * environment. Admin and masterdata keep today's answer (no XSRF cookie, no X-XSRF-TOKEN header,
 * no CSRF check); PMS keeps its own (cookie on every response, header for browsers, browser
 * writes need the token).
 * </p>
 */
public class PmsCsrfPerPathTest {

	private static final Path ADMIN_CONFIG = Paths.get("..", "local-dev-setup", "deps", "mosip-config",
			"admin-default.properties");

	private static final String ORIGIN = "http://localhost:4200";

	private static final String COOKIE = "XSRF-TOKEN";

	private static final String HEADER = "X-XSRF-TOKEN";

	@Test
	public void localStackConfigTurnsCsrfOnWithAdminOnTheIgnoreList() throws IOException {
		StandardEnvironment host = mergedEnvironment();

		assertEquals("false", host.getPropertySources().get("admin-default").getProperty("mosip.security.csrf-enable"));
		assertEquals("true", host.getProperty("mosip.security.csrf-enable"));
		List<String> ignore = List.of(host.getProperty("mosip.kernel.csrf_ignore.url", String[].class));
		assertTrue(ignore.containsAll(List.of("/v1/admin/**", "/v1/masterdata/**")));
		assertEquals("/v1/partnermanager,/v1/policymanager",
				host.getProperty(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY));
	}

	@Test
	public void adminAndMasterdataGetNoXsrfCookieNoHeaderAndNoCheck() throws Exception {
		CsrfFilter filter = mergedCsrfFilter();
		for (String uri : List.of("/v1/admin/roles", "/v1/masterdata/languages", "/v1/admin/logout/user")) {
			MockHttpServletResponse get = new MockHttpServletResponse();
			MockFilterChain getChain = new MockFilterChain();
			filter.doFilter(browser("GET", uri), get, getChain);
			assertNotNull(uri, getChain.getRequest());
			assertNull(uri + " must carry no XSRF cookie, as standalone admin", get.getCookie(COOKIE));
			assertNull(uri, get.getHeader("Set-Cookie"));
			assertNull(uri, get.getHeader(HEADER));

			MockHttpServletResponse post = new MockHttpServletResponse();
			MockFilterChain postChain = new MockFilterChain();
			filter.doFilter(browser("POST", uri), post, postChain);
			assertEquals(uri, 200, post.getStatus());
			assertNotNull(uri + " browser write without token must pass, as standalone admin", postChain.getRequest());
			assertNull(uri, post.getHeader("Set-Cookie"));
		}
	}

	@Test
	public void pmsPathsKeepStandalonePmsCsrf() throws Exception {
		CsrfFilter filter = mergedCsrfFilter();
		for (String uri : List.of("/v1/partnermanager/partners", "/v1/policymanager/policies/group/all")) {
			MockHttpServletResponse get = new MockHttpServletResponse();
			filter.doFilter(request("GET", uri), get, new MockFilterChain());
			Cookie cookie = get.getCookie(COOKIE);
			assertNotNull(uri + " sets the XSRF cookie, as standalone PMS", cookie);
			assertEquals("/", cookie.getPath());

			MockHttpServletResponse browserGet = new MockHttpServletResponse();
			filter.doFilter(browser("GET", uri), browserGet, new MockFilterChain());
			assertNotNull(uri, browserGet.getHeader(HEADER));

			MockHttpServletResponse post = new MockHttpServletResponse();
			MockFilterChain postChain = new MockFilterChain();
			filter.doFilter(browser("POST", uri), post, postChain);
			assertEquals(uri, 403, post.getStatus());
			assertNull(postChain.getRequest());

			MockHttpServletRequest withToken = browser("POST", uri);
			withToken.setCookies(new Cookie(COOKIE, cookie.getValue()));
			withToken.addHeader(HEADER, cookie.getValue());
			MockHttpServletResponse accepted = new MockHttpServletResponse();
			filter.doFilter(withToken, accepted, new MockFilterChain());
			assertEquals(uri, 200, accepted.getStatus());
		}
	}

	/** The merged environment: local-stack admin config as the application, PMS's view of it for PMS. */
	private static StandardEnvironment mergedEnvironment() throws IOException {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addLast(new MapPropertySource("hosts",
				Map.of("mosip.admin.host", "admin.local", "mosip.pmp.host", "pmp.local")));
		host.getPropertySources()
				.addLast(new ResourcePropertySource("admin-default", new FileSystemResource(ADMIN_CONFIG.toFile())));
		PmsSecurityEnvironmentPostProcessor.apply(host, PmsCodeEnvironment.of(host));
		return host;
	}

	/** The adapter's CSRF filter for the merged environment, post-processed by PMS's CsrfRequestHandlerConfig. */
	private static CsrfFilter mergedCsrfFilter() throws IOException {
		StandardEnvironment host = mergedEnvironment();
		CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
		repository.setCookiePath("/");
		CsrfFilter filter = new CsrfFilter(repository);
		List<RequestMatcher> ignored = new ArrayList<>();
		for (String pattern : host.getProperty("mosip.kernel.csrf_ignore.url", String[].class)) {
			ignored.add(PathPatternRequestMatcher.withDefaults().matcher(pattern));
		}
		filter.setRequireCsrfProtectionMatcher(new AndRequestMatcher(CsrfFilter.DEFAULT_CSRF_MATCHER,
				new NegatedRequestMatcher(new OrRequestMatcher(ignored))));

		AtomicReference<CsrfFilter> processed = new AtomicReference<>();
		new ApplicationContextRunner().withUserConfiguration(CsrfRequestHandlerConfig.class)
				.withInitializer(context -> context.getEnvironment().getPropertySources()
						.addFirst(host.getPropertySources().get(PmsSecurityEnvironmentPostProcessor.SOURCE_NAME)))
				.run(context -> processed.set((CsrfFilter) context
						.getBean("csrfXorTokenPostProcessor", BeanPostProcessor.class)
						.postProcessBeforeInitialization(filter, "csrfFilter")));
		return processed.get();
	}

	private static MockHttpServletRequest request(String method, String uri) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
		request.setServletPath(uri);
		return request;
	}

	private static MockHttpServletRequest browser(String method, String uri) {
		MockHttpServletRequest request = request(method, uri);
		request.addHeader("Origin", ORIGIN);
		return request;
	}
}
