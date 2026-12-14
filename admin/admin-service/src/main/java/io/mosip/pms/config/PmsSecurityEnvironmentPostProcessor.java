package io.mosip.pms.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import io.mosip.pms.common.config.CsrfRequestHandlerConfig;

/**
 * Security settings of the kernel auth adapter for PMS embedded in admin-service (DESIGN
 * security_advice; decisions Q1 and Q2, no adapter change).
 * <p>
 * The adapter has one configuration per application, read from the application environment.
 * PMS's own values carry the prefix {@code pms.} and are read through {@link PmsCodeEnvironment}; this
 * post-processor puts a highest-precedence source {@value #SOURCE_NAME} into
 * the application environment with:
 * </p>
 * <ul>
 * <li>the allowed audience: admin's list (as the adapter resolves it for this application) plus
 * the PMS list (as standalone PMS resolved it); {@link PmsAudienceGuardFilter} then lets each
 * path accept only its own service's audiences, from the per-service lists published under
 * {@value #GUARD_PREFIX}. The audience check switch stays admin's: the guard applies PMS's own switch
 * on the PMS paths (FCR1-3);</li>
 * <li>{@code mosip.service.end-points}: admin's values plus PMS's. {@code auth.allowed.urls} stays admin's: only
 * the login reads it, and the PMS login reads PMS's own value (FCR1-3);</li>
 * <li>{@code mosip.global.end-points}: the application's list plus the PMS no-auth paths, with
 * PMS's any-depth {@code /**}{@code /actuator/**} and {@code /**}{@code /v3/api-docs[/**]} entries
 * rewritten under the partner prefix ({@link #pmsNoAuthEndPoints});</li>
 * <li>CSRF per path (Q2): when PMS has CSRF on and admin has it off, CSRF is switched on, admin's
 * and masterdata's prefixes go on {@code mosip.kernel.csrf_ignore.url}, and PMS's CSRF handling
 * ({@link CsrfRequestHandlerConfig}) is limited to the PMS prefixes, so admin responses carry no
 * XSRF cookie, and the root {@code /logout} keeps its CSRF-off behaviour
 * ({@value #ROOT_LOGOUT_WITHOUT_CSRF}, {@link PmsRootLogoutPostProcessor}). In the opposite case the
 * PMS prefixes go on the ignore list. PMS's CSRF handling follows PMS's switch
 * ({@link CsrfRequestHandlerConfig#ENABLED_PROPERTY}); with CSRF on for both, it is limited to the PMS prefixes
 * and admin's paths keep the adapter's own handling (FCR1-2).</li>
 * </ul>
 * <p>
 * A no-op unless a {@code pms.} setting exists and {@value PmsModuleImportConfig#ENABLED_PROPERTY}
 * is not {@code false}. Rollback: remove the {@code spring.factories} entry.
 * </p>
 */
public class PmsSecurityEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	/** Runs right after {@link PmsConfigEnvironmentPostProcessor}. */
	public static final int ORDER = PmsConfigEnvironmentPostProcessor.ORDER + 1;

	/** Name of the property source this post-processor adds. */
	public static final String SOURCE_NAME = "pmsSecurity";

	/** Allowed audience key of the adapter; the adapter first reads it suffixed with the application name. */
	static final String AUDIENCE = "auth.server.admin.allowed.audience";

	/** Audience check switch of the adapter (default {@code true}). */
	static final String AUDIENCE_VALIDATE = "auth.server.admin.audience.claim.validate";

	static final String SERVICE_END_POINTS = "mosip.service.end-points";

	static final String GLOBAL_END_POINTS = "mosip.global.end-points";

	static final String CSRF_ENABLE = "mosip.security.csrf-enable";

	static final String CSRF_IGNORE = "mosip.kernel.csrf_ignore.url";

	static final String APPLICATION_NAME = "spring.application.name";

	static final String PARTNER_PATH_PREFIX = "mosip.pms.partner.path-prefix";

	static final String POLICY_PATH_PREFIX = "mosip.pms.policy.path-prefix";

	/** Admin and masterdata prefixes kept on the adapter's CSRF ignore list (Q2). */
	static final List<String> ADMIN_CSRF_IGNORE = List.of("/v1/admin/**", "/v1/masterdata/**");

	/** Keys read by {@link PmsAudienceGuardFilter}. */
	public static final String GUARD_PREFIX = "mosip.admin.pms.security.";

	/** {@code true} when this post-processor ran; turns the audience guard on. */
	public static final String GUARD_ENABLED = GUARD_PREFIX + "audience-guard";

	public static final String ADMIN_AUDIENCE = GUARD_PREFIX + "admin-audience";

	public static final String PMS_AUDIENCE = GUARD_PREFIX + "pms-audience";

	public static final String ADMIN_AUDIENCE_VALIDATE = GUARD_PREFIX + "admin-audience-validate";

	public static final String PMS_AUDIENCE_VALIDATE = GUARD_PREFIX + "pms-audience-validate";

	/**
	 * {@code true} when this post-processor switched CSRF on for PMS: the root {@code /logout} then keeps
	 * its CSRF-off behaviour ({@link PmsRootLogoutPostProcessor}, decision logout_and_redirect).
	 */
	public static final String ROOT_LOGOUT_WITHOUT_CSRF = GUARD_PREFIX + "root-logout-without-csrf";

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		if (!environment.getProperty(PmsModuleImportConfig.ENABLED_PROPERTY, Boolean.class, Boolean.TRUE)
				|| environment.getPropertySources().contains(SOURCE_NAME)) {
			return;
		}
		PmsCodeEnvironment pms = PmsCodeEnvironment.of(environment);
		if (pms != null) {
			apply(environment, pms);
		}
	}

	/**
	 * Adds {@value #SOURCE_NAME} to {@code host}, built from {@code host} and {@code pms}.
	 *
	 * @param host the application environment
	 * @param pms  the PMS view of it
	 */
	public static void apply(ConfigurableEnvironment host, Environment pms) {
		Map<String, Object> values = new LinkedHashMap<>();
		String partnerPrefix = pms.getProperty(PARTNER_PATH_PREFIX, PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX);
		String policyPrefix = pms.getProperty(POLICY_PATH_PREFIX, PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX);

		String hostApplication = applicationName(host);
		List<String> adminAudience = audience(host, hostApplication);
		List<String> pmsAudience = audience(pms, PmsConfigEnvironmentPostProcessor.APPLICATION_NAME);
		values.put(hostApplication == null ? AUDIENCE : AUDIENCE + "." + hostApplication,
				String.join(",", union(adminAudience, pmsAudience)));
		boolean adminValidate = host.getProperty(AUDIENCE_VALIDATE, Boolean.class, Boolean.TRUE);
		boolean pmsValidate = pms.getProperty(AUDIENCE_VALIDATE, Boolean.class, Boolean.TRUE);
		values.put(GUARD_ENABLED, Boolean.TRUE.toString());
		values.put(ADMIN_AUDIENCE, String.join(",", adminAudience));
		values.put(PMS_AUDIENCE, String.join(",", pmsAudience));
		values.put(ADMIN_AUDIENCE_VALIDATE, Boolean.toString(adminValidate));
		values.put(PMS_AUDIENCE_VALIDATE, Boolean.toString(pmsValidate));

		putIndexed(values, SERVICE_END_POINTS, union(list(host, SERVICE_END_POINTS), list(pms, SERVICE_END_POINTS)));
		putIndexed(values, GLOBAL_END_POINTS, union(list(host, GLOBAL_END_POINTS), pmsNoAuthEndPoints(partnerPrefix)));

		boolean adminCsrf = host.getProperty(CSRF_ENABLE, Boolean.class, Boolean.FALSE);
		boolean pmsCsrf = pms.getProperty(CSRF_ENABLE, Boolean.class, Boolean.FALSE);
		List<String> csrfIgnore = csv(host.getProperty(CSRF_IGNORE));
		if (pmsCsrf && adminCsrf) {
			values.put(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY, partnerPrefix + "," + policyPrefix);
			values.put(CsrfRequestHandlerConfig.OUTSIDE_PREFIXES_UNCHANGED_PROPERTY, Boolean.TRUE.toString());
		} else if (pmsCsrf) {
			values.put(CSRF_ENABLE, Boolean.TRUE.toString());
			values.put(CSRF_IGNORE, String.join(",", union(csrfIgnore, ADMIN_CSRF_IGNORE)));
			values.put(CsrfRequestHandlerConfig.PATH_PREFIXES_PROPERTY, partnerPrefix + "," + policyPrefix);
			values.put(ROOT_LOGOUT_WITHOUT_CSRF, Boolean.TRUE.toString());
		} else if (adminCsrf && !pmsCsrf) {
			// CsrfRequestHandlerConfig is active (admin's switch) but PMS has CSRF off
			values.put(CsrfRequestHandlerConfig.ENABLED_PROPERTY, Boolean.FALSE.toString());
			values.put(CSRF_IGNORE, String.join(",", union(csrfIgnore, List.of(partnerPrefix + "/**", policyPrefix + "/**"))));
		}
		host.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, values));
	}

	/**
	 * PMS's own no-auth paths (its {@code application.properties} {@code mosip.global.end-points[38..42]},
	 * which stays out of the embedded jar), and its any-depth actuator and api-docs entries rewritten
	 * under the partner prefix.
	 *
	 * @param partnerPrefix the partner management path prefix
	 * @return the paths to add to the application's no-auth list
	 */
	static List<String> pmsNoAuthEndPoints(String partnerPrefix) {
		return List.of(partnerPrefix + "/actuator/**", partnerPrefix + "/v3/api-docs",
				partnerPrefix + "/v3/api-docs/**", partnerPrefix + "/swagger-ui.html", partnerPrefix + "/login/**",
				partnerPrefix + "/csrf", partnerPrefix + "/error**", partnerPrefix + "/login-redirect/**");
	}

	/** The application name as the adapter derives it: the first entry of {@code spring.application.name}. */
	static String applicationName(Environment environment) {
		List<String> names = csv(environment.getProperty(APPLICATION_NAME));
		return names.isEmpty() ? null : names.get(0);
	}

	/** The allowed audience as the adapter resolves it: the application-suffixed key, else the plain key. */
	static List<String> audience(Environment environment, String applicationName) {
		String plain = environment.getProperty(AUDIENCE);
		String value = applicationName == null ? plain : environment.getProperty(AUDIENCE + "." + applicationName, plain);
		return csv(value);
	}

	private static List<String> list(Environment environment, String key) {
		return Binder.get(environment).bind(key, Bindable.listOf(String.class)).orElse(List.of()).stream()
				.map(String::trim).filter(value -> !value.isEmpty()).toList();
	}

	static List<String> csv(String value) {
		if (value == null || value.isBlank()) {
			return List.of();
		}
		return Arrays.stream(value.split(",")).map(String::trim).filter(item -> !item.isEmpty()).toList();
	}

	static List<String> union(List<String> first, List<String> second) {
		Set<String> union = new LinkedHashSet<>(first);
		union.addAll(second);
		return new ArrayList<>(union);
	}

	private static void putIndexed(Map<String, Object> values, String key, List<String> items) {
		if (items.isEmpty()) {
			return;
		}
		for (int i = 0; i < items.size(); i++) {
			values.put(key + "[" + i + "]", items.get(i));
		}
	}
}
