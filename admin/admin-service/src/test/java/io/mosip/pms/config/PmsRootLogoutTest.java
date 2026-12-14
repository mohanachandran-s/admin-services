package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.servlet.Filter;

import org.junit.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import io.mosip.pms.common.config.CsrfRequestHandlerConfig;
import io.mosip.pms.config.PmsApiPathConfig;

/**
 * PMS-INTO-ADMIN batch 14, decision logout_and_redirect: the root {@code /logout} of the merged
 * application, with CSRF switched on for PMS (batch 13), answers every method exactly as it did
 * with CSRF off (before batch 13, and admin standalone).
 * <p>
 * The security chain is built as the kernel auth adapter's {@code SecurityConfig} builds it (Spring
 * Security's default {@code HttpSecurity}, CSRF on or off with {@code mosip.kernel.csrf_ignore.url}
 * and the adapter's cookie repository), from the local stack's admin config, which has the PMS settings,
 * with PMS's {@link CsrfRequestHandlerConfig} and admin's {@link PmsServiceModuleConfig}.
 * </p>
 */
public class PmsRootLogoutTest {

	private static final Path ADMIN_CONFIG = Paths.get("..", "local-dev-setup", "deps", "mosip-config",
			"admin-default.properties");

	private static final List<String> METHODS = List.of("GET", "POST", "PUT", "DELETE", "PATCH");

	@Test
	public void rootLogoutAnswersEveryMethodAsWithoutCsrf() throws Exception {
		StandardEnvironment merged = mergedEnvironment();
		assertEquals("true", merged.getProperty("mosip.security.csrf-enable"));
		assertEquals("true", merged.getProperty(PmsSecurityEnvironmentPostProcessor.ROOT_LOGOUT_WITHOUT_CSRF));
		try (AnnotationConfigWebApplicationContext before = context(adminEnvironment());
				AnnotationConfigWebApplicationContext after = context(merged)) {
			assertFalse(before.containsBean("pmsRootLogoutPostProcessor"));
			assertTrue(after.containsBean("pmsRootLogoutPostProcessor"));
			for (String method : METHODS) {
				for (boolean browser : new boolean[] { false, true }) {
					Answer expected = call(before, method, browser);
					Answer actual = call(after, method, browser);
					assertEquals(method + " browser=" + browser, expected, actual);
				}
			}
			Answer get = call(after, "GET", true);
			assertEquals(302, get.status());
			assertEquals("/login?logout", get.location());
			assertNull(get.setCookie());
			assertFalse(get.passedOn());
		}
	}

	@Test
	public void withoutThePostProcessorCsrfChangesTheRootLogout() throws Exception {
		StandardEnvironment merged = mergedEnvironment();
		merged.getPropertySources().addFirst(new MapPropertySource("off",
				Map.of(PmsSecurityEnvironmentPostProcessor.ROOT_LOGOUT_WITHOUT_CSRF, "false")));
		try (AnnotationConfigWebApplicationContext before = context(adminEnvironment());
				AnnotationConfigWebApplicationContext unfixed = context(merged)) {
			assertFalse(unfixed.containsBean("pmsRootLogoutPostProcessor"));
			assertNotEquals(call(before, "GET", true), call(unfixed, "GET", true));
			assertNotEquals(call(before, "POST", true), call(unfixed, "POST", true));
		}
	}

	@Test
	public void adminStandaloneGetsNoFlag() {
		StandardEnvironment admin = adminEnvironment();
		assertNull(admin.getProperty(PmsSecurityEnvironmentPostProcessor.ROOT_LOGOUT_WITHOUT_CSRF));
	}

	@Test
	public void otherBeansAndOtherHandlersAreLeftAlone() {
		PmsRootLogoutPostProcessor postProcessor = new PmsRootLogoutPostProcessor();
		Object other = new Object();
		assertSame(other, postProcessor.postProcessAfterInitialization(other, "other"));

		SecurityContextLogoutHandler single = new SecurityContextLogoutHandler();
		LogoutFilter filter = new LogoutFilter("/", single);
		Object composite = ReflectionTestUtils.getField(filter, "handler");
		assertSame(filter, postProcessor.postProcessAfterInitialization(filter, "logoutFilter"));
		assertSame("no CsrfLogoutHandler: handler kept", composite, ReflectionTestUtils.getField(filter, "handler"));
		RequestMatcher matcher = (RequestMatcher) ReflectionTestUtils.getField(filter, "logoutRequestMatcher");
		assertNotNull(matcher);
		assertTrue(matcher.matches(request("GET", "/logout", false)));
		assertFalse(matcher.matches(request("PATCH", "/logout", false)));
		assertFalse(matcher.matches(request("GET", "/v1/admin/logout", false)));

		LogoutFilter nonComposite = new LogoutFilter("/", single);
		ReflectionTestUtils.setField(nonComposite, "handler", single);
		PmsRootLogoutPostProcessor.restoreLogoutWithoutCsrf(nonComposite);
		assertSame(single, ReflectionTestUtils.getField(nonComposite, "handler"));
	}

	@Test
	public void missingFieldFailsLoudly() {
		assertThrows(IllegalStateException.class, () -> ReflectionTestUtils
				.invokeMethod(PmsRootLogoutPostProcessor.class, "field", LogoutFilter.class, "absent"));
	}

	/** What a client sees of one request. */
	record Answer(int status, String location, String setCookie, boolean passedOn) {
	}

	private static Answer call(AnnotationConfigWebApplicationContext context, String method, boolean browser)
			throws Exception {
		Filter chain = context.getBean("springSecurityFilterChain", Filter.class);
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain next = new MockFilterChain();
		chain.doFilter(request(method, "/logout", browser), response, next);
		List<String> cookies = response.getHeaders("Set-Cookie");
		return new Answer(response.getStatus(), response.getHeader("Location"),
				cookies.isEmpty() ? null : String.join("|", cookies), next.getRequest() != null);
	}

	private static MockHttpServletRequest request(String method, String uri, boolean browser) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
		request.setServletPath(uri);
		if (browser) {
			request.addHeader("Origin", "http://localhost:4200");
		}
		return request;
	}

	private static AnnotationConfigWebApplicationContext context(StandardEnvironment environment) {
		AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
		context.setServletContext(new MockServletContext());
		context.setEnvironment(environment);
		context.register(AdapterLikeSecurity.class, CsrfRequestHandlerConfig.class, PmsApiPathConfig.class,
				PmsServiceModuleConfig.class);
		context.refresh();
		return context;
	}

	/** Admin's local-stack config alone: CSRF off, as before batch 13 and as admin standalone. */
	private static StandardEnvironment adminEnvironment() {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addLast(new MapPropertySource("hosts",
				Map.of("mosip.admin.host", "admin.local", "mosip.pmp.host", "pmp.local")));
		try {
			host.getPropertySources()
					.addLast(new ResourcePropertySource("admin-default", new FileSystemResource(ADMIN_CONFIG.toFile())));
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return host;
	}

	/** The merged environment: admin's config as the application, PMS's view of it for PMS. */
	private static StandardEnvironment mergedEnvironment() throws IOException {
		StandardEnvironment host = adminEnvironment();
		PmsSecurityEnvironmentPostProcessor.apply(host, PmsCodeEnvironment.of(host));
		return host;
	}

	/**
	 * The chain of the adapter's {@code SecurityConfig.securityFilterChain}, as far as logout and CSRF
	 * go: the default {@code HttpSecurity}, CSRF from {@code mosip.security.csrf-enable} with the
	 * {@code mosip.kernel.csrf_ignore.url} list and a cookie repository on path {@code /}.
	 */
	@EnableWebSecurity
	static class AdapterLikeSecurity {

		@Bean
		SecurityFilterChain securityFilterChain(HttpSecurity http, Environment environment) throws Exception {
			if (environment.getProperty("mosip.security.csrf-enable", Boolean.class, Boolean.FALSE)) {
				List<RequestMatcher> ignored = new ArrayList<>();
				for (String pattern : environment.getProperty("mosip.kernel.csrf_ignore.url", String[].class,
						new String[0])) {
					ignored.add(PathPatternRequestMatcher.withDefaults().matcher(pattern));
				}
				CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
				repository.setCookiePath("/");
				http.csrf(csrf -> csrf.ignoringRequestMatchers(ignored.toArray(RequestMatcher[]::new))
						.csrfTokenRepository(repository));
			} else {
				http.csrf(csrf -> csrf.disable());
			}
			http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll());
			return http.build();
		}
	}
}
