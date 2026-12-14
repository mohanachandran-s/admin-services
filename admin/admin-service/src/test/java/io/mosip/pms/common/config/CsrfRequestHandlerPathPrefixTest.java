/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.common.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * PMS-INTO-ADMIN batch 13: {@code mosip.pms.csrf.path-prefixes} limits PMS's CSRF handling to the PMS
 * paths when PMS is embedded in admin-service; without it every path is handled as before
 * ({@link CsrfRequestHandlerConfigTest}).
 */
public class CsrfRequestHandlerPathPrefixTest {

	private static final List<String> PREFIXES = List.of("/v1/partnermanager", "/v1/policymanager");

	@Test
	public void pathOutsideThePrefixesGetsNoCookieNoHeaderAndNoCheck() throws Exception {
		CsrfFilter filter = filter(PREFIXES);

		MockHttpServletResponse get = new MockHttpServletResponse();
		filter.doFilter(browser("GET", "/v1/admin/roles"), get, new MockFilterChain());
		assertNull(get.getCookie(CsrfRequestHandlerConfig.XSRF_COOKIE_NAME));
		assertNull(get.getHeader("X-XSRF-TOKEN"));

		MockHttpServletResponse post = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(browser("POST", "/v1/admin/roles"), post, chain);
		assertEquals(200, post.getStatus());
		assertNotNull(chain.getRequest());
	}

	@Test
	public void pathUnderAPrefixIsHandled() throws Exception {
		CsrfFilter filter = filter(PREFIXES);

		MockHttpServletResponse get = new MockHttpServletResponse();
		filter.doFilter(browser("GET", "/v1/partnermanager/partners"), get, new MockFilterChain());
		assertNotNull(get.getCookie(CsrfRequestHandlerConfig.XSRF_COOKIE_NAME));
		assertNotNull(get.getHeader("X-XSRF-TOKEN"));

		MockHttpServletResponse post = new MockHttpServletResponse();
		filter.doFilter(browser("POST", "/v1/policymanager"), post, new MockFilterChain());
		assertEquals(403, post.getStatus());
	}

	@Test
	public void prefixMatchingIsBySegmentAndWithoutTheContextPath() {
		assertTrue(CsrfRequestHandlerConfig.isUnderPrefixes(new MockHttpServletRequest("GET", "/any"), List.of()));
		assertTrue(CsrfRequestHandlerConfig.isUnderPrefixes(new MockHttpServletRequest("GET", "/v1/partnermanager"),
				PREFIXES));
		assertFalse(CsrfRequestHandlerConfig
				.isUnderPrefixes(new MockHttpServletRequest("GET", "/v1/partnermanagerx/a"), PREFIXES));

		MockHttpServletRequest withContext = new MockHttpServletRequest("GET", "/ctx/v1/policymanager/a");
		withContext.setContextPath("/ctx");
		assertTrue(CsrfRequestHandlerConfig.isUnderPrefixes(withContext, PREFIXES));

		MockHttpServletRequest noUri = new MockHttpServletRequest();
		noUri.setRequestURI(null);
		assertFalse(CsrfRequestHandlerConfig.isUnderPrefixes(noUri, PREFIXES));
	}

	@Test
	public void beanReadsThePrefixesFromTheEnvironment() {
		new ApplicationContextRunner().withUserConfiguration(CsrfRequestHandlerConfig.class)
				.withPropertyValues("mosip.security.csrf-enable=true",
						CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY + "=/v1/partnermanager,/v1/policymanager")
				.run(context -> {
					CsrfFilter filter = (CsrfFilter) context.getBean("csrfXorTokenPostProcessor", BeanPostProcessor.class)
							.postProcessBeforeInitialization(newFilter(), "csrfFilter");
					MockHttpServletResponse admin = new MockHttpServletResponse();
					filter.doFilter(browser("GET", "/v1/admin/roles"), admin, new MockFilterChain());
					assertNull(admin.getCookie(CsrfRequestHandlerConfig.XSRF_COOKIE_NAME));
					MockHttpServletResponse pms = new MockHttpServletResponse();
					filter.doFilter(browser("GET", "/v1/partnermanager/x"), pms, new MockFilterChain());
					assertNotNull(pms.getCookie(CsrfRequestHandlerConfig.XSRF_COOKIE_NAME));
				});
	}

	private static CsrfFilter filter(List<String> prefixes) {
		return (CsrfFilter) CsrfRequestHandlerConfig.createCsrfPostProcessor(prefixes)
				.postProcessBeforeInitialization(newFilter(), "csrfFilter");
	}

	/**
	 * Security review F3: Spring routes {@code /v1/%70olicymanager/...} to the policy controllers, so CSRF must
	 * apply to it as to {@code /v1/policymanager/...}: a cross-site POST without a token is refused.
	 */
	@Test
	public void encodedPrefixIsUnderThePrefixAndKeepsCsrf() throws Exception {
		for (String path : new String[] { "/v1/%70olicymanager/policies/search", "/v1/%70artnermanager/partners/search",
				"/v1/policymanager;x=1/policies/search", "//v1/partnermanager/partners/search" }) {
			assertTrue(path, CsrfRequestHandlerConfig.isUnderPrefixes(new MockHttpServletRequest("POST", path), PREFIXES));

			MockHttpServletResponse post = new MockHttpServletResponse();
			MockFilterChain chain = new MockFilterChain();
			filter(PREFIXES).doFilter(browser("POST", path), post, chain);
			assertEquals(path, 403, post.getStatus());
			assertNull(path, chain.getRequest());
		}
		assertFalse(CsrfRequestHandlerConfig.isUnderPrefixes(new MockHttpServletRequest("GET", "/v1/%61dmin/roles"),
				PREFIXES));
	}

	private static CsrfFilter newFilter() {
		return new CsrfFilter(CookieCsrfTokenRepository.withHttpOnlyFalse());
	}

	private static MockHttpServletRequest browser(String method, String uri) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
		request.addHeader("Origin", "http://localhost:4200");
		return request;
	}
}
