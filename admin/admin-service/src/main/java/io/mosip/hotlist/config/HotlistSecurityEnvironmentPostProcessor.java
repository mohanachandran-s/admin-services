package io.mosip.hotlist.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import io.mosip.mergedadmin.security.AdminAudienceCapture;
import io.mosip.mergedadmin.security.ModuleAudienceGuardConfig;
import io.mosip.pms.config.PmsSecurityEnvironmentPostProcessor;

/**
 * Security settings of the kernel auth adapter for hotlist embedded in admin-service (DESIGN section 4a.2, ADR-HTL-6,
 * user decision "Hotlist rule").
 * <p>
 * Puts a highest-precedence source {@value #SOURCE_NAME} into the application environment with:
 * </p>
 * <ul>
 * <li>the allowed audience, under the adapter's key form ({@code auth.server.admin.allowed.audience[.<app>]}): the
 * adapter's current list (admin's, or admin's and PMS's) plus {@value #ALLOWED_AUDIENCES};</li>
 * <li>{@code mosip.global.end-points}: the current list plus the hotlist no-auth paths ({@link #NO_AUTH_END_POINTS},
 * N1);</li>
 * <li>{@value #GUARD_ENABLED}{@code =true} with the hotlist audience and its switch, from which
 * {@code HotlistServiceModuleConfig#hotlistAudiencePathRule} lets {@code /v1/hotlist} accept only the hotlist
 * audience. Admin's rule comes from {@link AdminAudienceCapture}, captured here first if PMS did not.</li>
 * </ul>
 * <p>
 * Runs after {@link PmsSecurityEnvironmentPostProcessor}, so its union and no-auth paths are kept. A no-op when
 * {@value HotlistModuleImportConfig#ENABLED_PROPERTY} is {@code false} or the source exists. Rollback: remove the
 * {@code spring.factories} entry.
 * </p>
 */
public class HotlistSecurityEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	/** Runs right after the PMS security post-processor. */
	public static final int ORDER = PmsSecurityEnvironmentPostProcessor.ORDER + 1;

	/** Name of the property source this post-processor adds. */
	public static final String SOURCE_NAME = "hotlistSecurity";

	/** The audiences hotlist accepts (fail-fast, {@link HotlistConfigEnvironmentPostProcessor}). */
	public static final String ALLOWED_AUDIENCES = "mosip.hotlist.auth.allowed-audiences";

	/** The hotlist audience check switch (default {@code true}). */
	public static final String AUDIENCE_CLAIM_VALIDATE = "mosip.hotlist.auth.audience-claim-validate";

	/** Keys read by the hotlist audience rule. */
	public static final String GUARD_PREFIX = "mosip.admin.hotlist.security.";

	/** {@code true} when this post-processor ran; turns the module audience guard on. */
	public static final String GUARD_ENABLED = ModuleAudienceGuardConfig.HOTLIST_GUARD;

	public static final String HOTLIST_AUDIENCE = GUARD_PREFIX + "hotlist-audience";

	public static final String HOTLIST_AUDIENCE_VALIDATE = GUARD_PREFIX + "hotlist-audience-validate";

	static final String GLOBAL_END_POINTS = "mosip.global.end-points";

	/** Standalone hotlist's no-auth paths under its context path. */
	public static final List<String> NO_AUTH_END_POINTS = List.of(HotlistServiceModuleConfig.HOTLIST_PREFIX + "/actuator/**",
			HotlistServiceModuleConfig.HOTLIST_PREFIX + "/v3/api-docs",
			HotlistServiceModuleConfig.HOTLIST_PREFIX + "/v3/api-docs/**",
			HotlistServiceModuleConfig.HOTLIST_PREFIX + "/swagger-ui.html");

	@Override
	public int getOrder() {
		return ORDER;
	}

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		if (!environment.getProperty(HotlistModuleImportConfig.ENABLED_PROPERTY, Boolean.class, Boolean.TRUE)
				|| environment.getPropertySources().contains(SOURCE_NAME)) {
			return;
		}
		apply(environment);
	}

	/**
	 * Adds {@value #SOURCE_NAME} to {@code host}.
	 *
	 * @param host the application environment
	 */
	public static void apply(ConfigurableEnvironment host) {
		AdminAudienceCapture.capture(host);
		Map<String, Object> values = new LinkedHashMap<>();
		String application = AdminAudienceCapture.applicationName(host);
		List<String> hotlistAudience = AdminAudienceCapture.csv(host.getProperty(ALLOWED_AUDIENCES));
		values.put(AdminAudienceCapture.audienceKey(application), String.join(",",
				AdminAudienceCapture.union(AdminAudienceCapture.audience(host, application), hotlistAudience)));
		List<String> endPoints = AdminAudienceCapture.union(list(host, GLOBAL_END_POINTS), NO_AUTH_END_POINTS);
		for (int i = 0; i < endPoints.size(); i++) {
			values.put(GLOBAL_END_POINTS + "[" + i + "]", endPoints.get(i));
		}
		values.put(GUARD_ENABLED, Boolean.TRUE.toString());
		values.put(HOTLIST_AUDIENCE, String.join(",", hotlistAudience));
		values.put(HOTLIST_AUDIENCE_VALIDATE,
				Boolean.toString(host.getProperty(AUDIENCE_CLAIM_VALIDATE, Boolean.class, Boolean.TRUE)));
		host.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, values));
	}

	private static List<String> list(Environment environment, String key) {
		return Binder.get(environment).bind(key, Bindable.listOf(String.class)).orElse(List.of()).stream()
				.map(String::trim).filter(value -> !value.isEmpty()).toList();
	}
}
