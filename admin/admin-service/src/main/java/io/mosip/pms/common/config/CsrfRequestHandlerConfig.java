/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.common.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.session.SessionManagementFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.util.UrlPathHelper;

import java.util.List;
import java.util.function.Supplier;

/**
 * Configures CSRF handling for the kernel auth adapter under Spring Security 6.
 * Temporary workaround for the adapter's SecurityConfig, which sets no CSRF request handler and keeps the
 * default CSRF session strategy together with STATELESS sessions, so the XSRF-TOKEN cookie is cleared on every
 * request. PMS handles this here by using an XOR token handler and a no-op session strategy; the adapter does
 * not do this yet.
 * Active only when mosip.security.csrf-enable=true. The token is not rotated after login.
 * The portal runs on a different host and cannot read the API's cookie, so it gets its token from the
 * X-XSRF-TOKEN response header (exposed through the CORS policy in the helm charts). The XOR masking gives
 * the portal a readable token; it is not there for BREACH protection, as the raw cookie value is also accepted.
 * <p>
 * {@value #PATH_PREFIXES_PROPERTY} (absent by default: every path) limits all of this to requests under the listed
 * path prefixes. PMS embedded in admin-service sets it to the PMS prefixes, so admin's own paths get no XSRF cookie,
 * no X-XSRF-TOKEN header and no CSRF check, as before PMS was embedded (PMS-INTO-ADMIN, decision Q2).
 * </p>
 * <p>
 * Embedded, the condition above reads admin's switch, and {@code PmsSecurityEnvironmentPostProcessor} publishes
 * PMS's own: {@value #ENABLED_PROPERTY} ({@code false}: none of this applies, so admin's CSRF handling stays the
 * adapter's) and, when both admin and PMS have CSRF on, {@value #OUTSIDE_PREFIXES_UNCHANGED_PROPERTY}: outside the
 * path prefixes the adapter's own token handler, CSRF check and session strategy stay in place (FCR1-2).
 * </p>
 */
@Configuration
@ConditionalOnProperty(name = "mosip.security.csrf-enable", havingValue = "true")
public class CsrfRequestHandlerConfig {

	private static final Logger LOGGER = LoggerFactory.getLogger(CsrfRequestHandlerConfig.class);

	/** Cookie name used by the adapter's CookieCsrfTokenRepository. */
	static final String XSRF_COOKIE_NAME = "XSRF-TOKEN";

	/** Path prefixes CSRF handling applies to; absent or empty means every path. */
	public static final String PATH_PREFIXES_PROPERTY = "mosip.pms.csrf.path-prefixes";

	/** {@code false} switches PMS's CSRF handling off (absent: on). */
	public static final String ENABLED_PROPERTY = "mosip.pms.csrf.enabled";

	/** {@code true}: outside {@value #PATH_PREFIXES_PROPERTY} the adapter's own CSRF handling is kept (absent: false). */
	public static final String OUTSIDE_PREFIXES_UNCHANGED_PROPERTY = "mosip.pms.csrf.outside-prefixes-unchanged";

	private static final BeanPostProcessor NO_OP = new BeanPostProcessor() {
	};

	/**
	 * Sends a new XOR token with every browser response and limits the token check to browser requests
	 * (and to {@value #PATH_PREFIXES_PROPERTY} when set).
	 */
	@Bean
	public static BeanPostProcessor csrfXorTokenPostProcessor(Environment environment) {
		if (!enabled(environment)) {
			return NO_OP;
		}
		return createCsrfPostProcessor(pathPrefixes(environment), outsidePrefixesUnchanged(environment));
	}

	static boolean enabled(Environment environment) {
		return environment.getProperty(ENABLED_PROPERTY, Boolean.class, Boolean.TRUE);
	}

	static List<String> pathPrefixes(Environment environment) {
		return Binder.get(environment).bind(PATH_PREFIXES_PROPERTY, Bindable.listOf(String.class)).orElse(List.of());
	}

	static boolean outsidePrefixesUnchanged(Environment environment) {
		return environment.getProperty(OUTSIDE_PREFIXES_UNCHANGED_PROPERTY, Boolean.class, Boolean.FALSE);
	}

	static BeanPostProcessor createCsrfPostProcessor() {
		return createCsrfPostProcessor(List.of());
	}

	static BeanPostProcessor createCsrfPostProcessor(List<String> pathPrefixes) {
		return createCsrfPostProcessor(pathPrefixes, false);
	}

	/**
	 * @param pathPrefixes     the prefixes PMS's handling applies to; empty: every path
	 * @param outsideUnchanged with prefixes: keep the filter's own handler and check outside them
	 */
	static BeanPostProcessor createCsrfPostProcessor(List<String> pathPrefixes, boolean outsideUnchanged) {
		List<String> prefixes = List.copyOf(pathPrefixes);
		boolean keepOutside = outsideUnchanged && !prefixes.isEmpty();
		return new BeanPostProcessor() {
			@Override
			public Object postProcessBeforeInitialization(Object bean, String beanName) {
				if (bean instanceof CsrfFilter csrfFilter) {
					CsrfTokenRequestHandler outside = keepOutside
							? (CsrfTokenRequestHandler) field(CsrfFilter.class, "requestHandler", csrfFilter)
							: null;
					XorCsrfTokenRequestHandler handler = new XorCsrfTokenRequestHandler(prefixes, outside);
					handler.setCsrfRequestAttributeName(null);
					csrfFilter.setRequestHandler(handler);
					LOGGER.info("CSRF request handler replaced with XOR token handler");

					java.lang.reflect.Field matcherField = ReflectionUtils.findField(CsrfFilter.class,
							"requireCsrfProtectionMatcher");
					if (matcherField == null) {
						throw new IllegalStateException(
								"CsrfFilter.requireCsrfProtectionMatcher not found; cannot limit CSRF checks to browser requests");
					}
					ReflectionUtils.makeAccessible(matcherField);
					RequestMatcher existing = (RequestMatcher) ReflectionUtils.getField(matcherField, csrfFilter);
					csrfFilter.setRequireCsrfProtectionMatcher(request -> isUnderPrefixes(request, prefixes)
							? existing.matches(request) && isBrowserRequest(request)
							: keepOutside && existing.matches(request));
					LOGGER.info("CSRF check limited to browser requests (Sec-Fetch-Site, Origin or Referer header present)");
					if (!prefixes.isEmpty()) {
						LOGGER.info("CSRF handling limited to path prefixes {}{}", prefixes,
								keepOutside ? "; the adapter's own CSRF handling applies outside them" : "");
					}
				}
				return bean;
			}
		};
	}

	/**
	 * Stops the session strategy from deleting the XSRF-TOKEN cookie on every request (under the path prefixes only
	 * when {@value #OUTSIDE_PREFIXES_UNCHANGED_PROPERTY} is set).
	 */
	@Bean
	public static BeanPostProcessor statelessSessionStrategyPostProcessor() {
		return new StatelessSessionStrategyPostProcessor();
	}

	/** Reads its settings from the environment when it gets one; without one: on, for every path. */
	static class StatelessSessionStrategyPostProcessor implements BeanPostProcessor, EnvironmentAware {

		private boolean enabled = true;
		private List<String> prefixes = List.of();
		private boolean keepOutside;

		@Override
		public void setEnvironment(Environment environment) {
			enabled = enabled(environment);
			prefixes = List.copyOf(pathPrefixes(environment));
			keepOutside = outsidePrefixesUnchanged(environment) && !prefixes.isEmpty();
		}

		@Override
		public Object postProcessBeforeInitialization(Object bean, String beanName) {
			if (enabled && bean instanceof SessionManagementFilter) {
				SessionAuthenticationStrategy existing = keepOutside
						? (SessionAuthenticationStrategy) field(SessionManagementFilter.class,
								"sessionAuthenticationStrategy", bean)
						: null;
				SessionAuthenticationStrategy strategy = (authentication, request, response) -> {
					if (existing != null && !isUnderPrefixes(request, prefixes)) {
						existing.onAuthentication(authentication, request, response);
					}
				};
				java.lang.reflect.Field field = ReflectionUtils.findField(SessionManagementFilter.class,
						"sessionAuthenticationStrategy");
				if (field != null) {
					ReflectionUtils.makeAccessible(field);
					ReflectionUtils.setField(field, bean, strategy);
					LOGGER.info("Session authentication strategy (CSRF token replace) disabled for stateless service{}",
							keepOutside ? " under " + prefixes : "");
				} else {
					throw new IllegalStateException(
							"SessionManagementFilter.sessionAuthenticationStrategy not found; CSRF cookie would be cleared on every request");
				}
			}
			return bean;
		}
	}

	private static Object field(Class<?> type, String name, Object target) {
		java.lang.reflect.Field field = ReflectionUtils.findField(type, name);
		if (field == null) {
			throw new IllegalStateException(type.getSimpleName() + "." + name
					+ " not found; cannot keep the adapter's own CSRF handling outside the PMS paths");
		}
		ReflectionUtils.makeAccessible(field);
		return ReflectionUtils.getField(field, target);
	}

	/**
	 * True if the request has Sec-Fetch-Site, Origin or Referer, which browsers send and scripts usually do not.
	 */
	static boolean isBrowserRequest(HttpServletRequest request) {
		return request.getHeader("Sec-Fetch-Site") != null || request.getHeader("Origin") != null
				|| request.getHeader("Referer") != null;
	}

	/**
	 * True if no prefix is given, or the request path is a prefix or lies under one. The path is the decoded path
	 * within the application ({@link UrlPathHelper}), the one the request is routed by, so an encoded prefix such as
	 * {@code /v1/%70olicymanager} is under the policy prefix.
	 */
	static boolean isUnderPrefixes(HttpServletRequest request, List<String> prefixes) {
		if (prefixes.isEmpty()) {
			return true;
		}
		if (request.getRequestURI() == null) {
			return false;
		}
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		for (String prefix : prefixes) {
			if (path.equals(prefix) || path.startsWith(prefix + "/")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Sends a new XOR token in the X-XSRF-TOKEN response header and accepts it, or the raw cookie value.
	 * Requests outside the configured path prefixes are left alone: no token is loaded, so no cookie is written.
	 */
	static class XorCsrfTokenRequestHandler implements CsrfTokenRequestHandler {

		private final XorCsrfTokenRequestAttributeHandler xorHandler = new XorCsrfTokenRequestAttributeHandler();
		private final CsrfTokenRequestAttributeHandler rawHandler = new CsrfTokenRequestAttributeHandler();
		private final List<String> pathPrefixes;
		/** The filter's own handler, used outside the prefixes; {@code null}: requests there are left alone. */
		private final CsrfTokenRequestHandler outside;

		XorCsrfTokenRequestHandler() {
			this(List.of());
		}

		XorCsrfTokenRequestHandler(List<String> pathPrefixes) {
			this(pathPrefixes, null);
		}

		XorCsrfTokenRequestHandler(List<String> pathPrefixes, CsrfTokenRequestHandler outside) {
			this.pathPrefixes = List.copyOf(pathPrefixes);
			this.outside = outside;
		}

		void setCsrfRequestAttributeName(String name) {
			xorHandler.setCsrfRequestAttributeName(name);
		}

		@Override
		public void handle(HttpServletRequest request, HttpServletResponse response,
				Supplier<CsrfToken> deferredCsrfToken) {
			if (!isUnderPrefixes(request, pathPrefixes)) {
				if (outside != null) {
					outside.handle(request, response, deferredCsrfToken);
				}
				return;
			}
			xorHandler.handle(request, response, deferredCsrfToken);
			if (isBrowserRequest(request)) {
				CsrfToken xorToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
				response.setHeader(xorToken.getHeaderName(), xorToken.getToken());
			}
		}

		@Override
		public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
			if (outside != null && !isUnderPrefixes(request, pathPrefixes)) {
				return outside.resolveCsrfTokenValue(request, csrfToken);
			}
			String actual = xorHandler.resolveCsrfTokenValue(request, csrfToken);
			boolean xorValid = actual != null && actual.equals(csrfToken.getToken());
			if (!xorValid) {
				actual = rawHandler.resolveCsrfTokenValue(request, csrfToken);
			}
			if (LOGGER.isDebugEnabled()) {
				boolean cookiePresent = false;
				if (request.getCookies() != null) {
					for (Cookie c : request.getCookies()) {
						if (XSRF_COOKIE_NAME.equals(c.getName())) {
							cookiePresent = true;
						}
					}
				}
				LOGGER.debug("CSRF check {}: cookiePresent={}, headerPresent={}, xor={}, match={}",
						request.getMethod(), cookiePresent, actual != null, xorValid,
						actual != null && actual.equals(csrfToken.getToken()));
			}
			return actual;
		}
	}
}
