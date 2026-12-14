package io.mosip.mergedadmin.httpfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;

import org.junit.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.CommonsRequestLoggingFilter;

/**
 * Admin's request filters: unchanged without {@link HttpFilterExclusions} (admin alone), and
 * skipping the declared prefixes with them (embedded PMS).
 */
public class HttpFilterConfigTest {

	private static final HttpFilterExclusions PMS = new HttpFilterExclusions(
			List.of("/v1/partnermanager", "/v1/policymanager"));

	@Test
	public void withoutExclusionsTheFiltersAreThePreMergeOnes() {
		HttpFilterConfig config = config();
		assertEquals(ReqResFilter.class, config.getReqResFilter().getClass());
		assertEquals(CommonsRequestLoggingFilter.class, config.logFilter().getClass());
	}

	@Test
	public void withExclusionsTheReqResFilterSkipsThosePrefixes() throws Exception {
		Filter filter = config(PMS).getReqResFilter();
		assertTrue(filter instanceof PathExcludingFilter);
		assertTrue(((PathExcludingFilter) filter).getDelegate() instanceof ReqResFilter);

		MockFilterChain pmsChain = new MockFilterChain();
		MockHttpServletRequest pmsRequest = new MockHttpServletRequest("GET", "/v1/partnermanager/partners");
		filter.doFilter(pmsRequest, new MockHttpServletResponse(), pmsChain);
		assertSame(pmsRequest, pmsChain.getRequest());

		MockFilterChain adminChain = new MockFilterChain();
		MockHttpServletRequest adminRequest = new MockHttpServletRequest("GET", "/v1/admin/packetstatusupdate");
		filter.doFilter(adminRequest, new MockHttpServletResponse(), adminChain);
		// ReqResFilter wraps the request to cache its body
		assertFalse(adminRequest == adminChain.getRequest());
	}

	@Test
	public void withExclusionsTheLogFilterSkipsThosePrefixes() throws Exception {
		CommonsRequestLoggingFilter filter = config(PMS).logFilter();
		FilterChain chain = mock(FilterChain.class);
		MockHttpServletRequest pmsRequest = new MockHttpServletRequest("POST", "/v1/policymanager/policies");
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(pmsRequest, response, chain);
		// not filtered: the original request goes down the chain
		verify(chain).doFilter(pmsRequest, response);

		MockFilterChain adminChain = new MockFilterChain();
		MockHttpServletRequest adminRequest = new MockHttpServletRequest("POST", "/v1/admin/bulkupload");
		filter.doFilter(adminRequest, new MockHttpServletResponse(), adminChain);
		// filtered: the logging filter wraps the request to read its payload
		assertFalse(adminRequest == adminChain.getRequest());
	}

	@Test
	public void pathExcludingFilterPassesLifecycleToItsDelegate() throws Exception {
		Filter delegate = mock(Filter.class);
		FilterConfig filterConfig = mock(FilterConfig.class);
		PathExcludingFilter filter = new PathExcludingFilter(delegate, List.of(PMS));
		filter.init(filterConfig);
		filter.destroy();
		verify(delegate).init(filterConfig);
		verify(delegate).destroy();

		FilterChain chain = mock(FilterChain.class);
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/policymanager");
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, chain);
		verify(chain).doFilter(request, response);
		verifyNoInteractions(filterConfig);
	}

	@Test
	public void exclusionsMatchWholePathSegmentsOnly() {
		assertTrue(PMS.excludes("/v1/partnermanager"));
		assertTrue(PMS.excludes("/v1/partnermanager/actuator/health"));
		assertFalse(PMS.excludes("/v1/partnermanagerx/partners"));
		assertFalse(PMS.excludes("/v1/admin/partnermanager"));
	}

	/**
	 * An encoded or non-canonical PMS path reaches PMS (Spring routes by the decoded path), so admin's filters must
	 * skip it as they skip the plain path, and must still run for an encoded admin path.
	 */
	@Test
	public void exclusionsApplyToTheDecodedPath() throws Exception {
		Filter reqRes = config(PMS).getReqResFilter();
		CommonsRequestLoggingFilter log = config(PMS).logFilter();
		for (String path : new String[] { "/v1/%70olicymanager/policies", "/v1/%70artnermanager/partners",
				"/v1/policymanager;x=1/policies", "//v1/partnermanager/partners" }) {
			MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
			MockFilterChain chain = new MockFilterChain();
			reqRes.doFilter(request, new MockHttpServletResponse(), chain);
			assertSame(path, request, chain.getRequest());

			MockFilterChain logChain = new MockFilterChain();
			log.doFilter(request, new MockHttpServletResponse(), logChain);
			assertSame(path, request, logChain.getRequest());
		}
		MockHttpServletRequest admin = new MockHttpServletRequest("POST", "/v1/%61dmin/bulkupload");
		MockFilterChain adminChain = new MockFilterChain();
		reqRes.doFilter(admin, new MockHttpServletResponse(), adminChain);
		assertFalse(admin == adminChain.getRequest());
	}

	private static HttpFilterConfig config(HttpFilterExclusions... exclusions) {
		StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
		for (int i = 0; i < exclusions.length; i++) {
			beanFactory.addBean("exclusions" + i, exclusions[i]);
		}
		return new HttpFilterConfig(beanFactory.getBeanProvider(HttpFilterExclusions.class));
	}
}
