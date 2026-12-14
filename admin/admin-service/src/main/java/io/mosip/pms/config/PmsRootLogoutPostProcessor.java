package io.mosip.pms.config;

import java.lang.reflect.Field;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.ReflectionUtils;

/**
 * Keeps the root {@value #LOGOUT_URL} of the merged application as it was before CSRF was switched
 * on for PMS (PMS-INTO-ADMIN batch 14, decision logout_and_redirect; no adapter change).
 * <p>
 * The kernel auth adapter builds its chain on Spring Security's default {@code HttpSecurity}, whose
 * {@code LogoutConfigurer} logs out on GET, POST, PUT or DELETE {@value #LOGOUT_URL} while CSRF is
 * off, and on POST only, with a {@link CsrfLogoutHandler} that expires the XSRF cookie, once CSRF is
 * on. When {@link PmsSecurityEnvironmentPostProcessor} switches CSRF on for PMS, this post-processor
 * gives the {@link LogoutFilter} back the matcher of the CSRF-off chain (built as
 * {@code LogoutConfigurer} builds it) and drops the {@link CsrfLogoutHandler}. The CSRF check itself
 * already skips {@value #LOGOUT_URL}: it is limited to the PMS prefixes
 * ({@code CsrfRequestHandlerConfig}).
 * </p>
 * Registered only by {@link PmsServiceModuleConfig} when
 * {@value PmsSecurityEnvironmentPostProcessor#ROOT_LOGOUT_WITHOUT_CSRF} is {@code true}.
 */
public class PmsRootLogoutPostProcessor implements BeanPostProcessor {

	/** The logout URL of Spring Security's default logout configuration. */
	public static final String LOGOUT_URL = "/logout";

	private static final Logger LOGGER = LoggerFactory.getLogger(PmsRootLogoutPostProcessor.class);

	@Override
	public Object postProcessAfterInitialization(Object bean, String beanName) {
		if (bean instanceof LogoutFilter logoutFilter) {
			restoreLogoutWithoutCsrf(logoutFilter);
		}
		return bean;
	}

	/**
	 * @return the logout matcher of a chain without CSRF: GET, POST, PUT or DELETE {@value #LOGOUT_URL}
	 */
	static RequestMatcher logoutWithoutCsrfMatcher() {
		PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
		return new OrRequestMatcher(paths.matcher(HttpMethod.GET, LOGOUT_URL),
				paths.matcher(HttpMethod.POST, LOGOUT_URL), paths.matcher(HttpMethod.PUT, LOGOUT_URL),
				paths.matcher(HttpMethod.DELETE, LOGOUT_URL));
	}

	static void restoreLogoutWithoutCsrf(LogoutFilter logoutFilter) {
		logoutFilter.setLogoutRequestMatcher(logoutWithoutCsrfMatcher());
		Field handlerField = field(LogoutFilter.class, "handler");
		Object handler = ReflectionUtils.getField(handlerField, logoutFilter);
		if (handler instanceof CompositeLogoutHandler composite) {
			@SuppressWarnings("unchecked")
			List<LogoutHandler> handlers = (List<LogoutHandler>) ReflectionUtils
					.getField(field(CompositeLogoutHandler.class, "logoutHandlers"), composite);
			List<LogoutHandler> kept = handlers.stream().filter(item -> !(item instanceof CsrfLogoutHandler))
					.toList();
			if (kept.size() != handlers.size()) {
				ReflectionUtils.setField(handlerField, logoutFilter, new CompositeLogoutHandler(kept));
			}
		}
		LOGGER.info("Root {} answers GET, POST, PUT and DELETE without CSRF handling, as before PMS was embedded",
				LOGOUT_URL);
	}

	private static Field field(Class<?> type, String name) {
		Field field = ReflectionUtils.findField(type, name);
		if (field == null) {
			throw new IllegalStateException(type.getName() + "." + name
					+ " not found; cannot keep the root " + LOGOUT_URL + " as it was without CSRF");
		}
		ReflectionUtils.makeAccessible(field);
		return field;
	}
}
