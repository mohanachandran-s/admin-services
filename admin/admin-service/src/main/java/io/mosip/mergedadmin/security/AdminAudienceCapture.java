package io.mosip.mergedadmin.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

/**
 * Admin's own allowed audience, captured once before any module's security post-processor widens the auth adapter's
 * list (DESIGN section 4a.1, ADR-HTL-6).
 * <p>
 * The auth adapter has one allowed-audience list per application. Each embedded module's security post-processor
 * (PMS, hotlist) replaces it with a union, so after the first one ran, the adapter's list is no longer admin's. The
 * first post-processor to run calls {@link #capture}; it records admin's list, resolved as the adapter resolves it,
 * in the source {@value #SOURCE_NAME}. Later calls do nothing, so admin's audience rule is the same whichever module
 * runs first. The source is added last: it overrides no setting.
 * </p>
 * <p>
 * Also holds the adapter's key resolution ({@link #applicationName}, {@link #audience}) and the list helpers the
 * module post-processors share.
 * </p>
 */
public final class AdminAudienceCapture {

	/** Name of the property source {@link #capture} adds. */
	public static final String SOURCE_NAME = "adminAudienceOriginal";

	/** Admin's allowed audience before any union (comma-separated). */
	public static final String ADMIN_AUDIENCE = "mosip.admin.security.admin-audience";

	/** Admin's audience check switch. */
	public static final String ADMIN_AUDIENCE_VALIDATE = "mosip.admin.security.admin-audience-validate";

	/** Allowed audience key of the adapter; the adapter first reads it suffixed with the application name. */
	public static final String AUDIENCE = "auth.server.admin.allowed.audience";

	/** Audience check switch of the adapter (default {@code true}). */
	public static final String AUDIENCE_VALIDATE = "auth.server.admin.audience.claim.validate";

	/** Application name key; the adapter uses its first entry. */
	public static final String APPLICATION_NAME = "spring.application.name";

	private AdminAudienceCapture() {
	}

	/**
	 * Records admin's allowed audience and its check switch in {@value #SOURCE_NAME}, unless that source exists.
	 *
	 * @param host the application environment
	 */
	public static void capture(ConfigurableEnvironment host) {
		if (host.getPropertySources().contains(SOURCE_NAME)) {
			return;
		}
		Map<String, Object> values = new LinkedHashMap<>();
		values.put(ADMIN_AUDIENCE, String.join(",", audience(host, applicationName(host))));
		values.put(ADMIN_AUDIENCE_VALIDATE,
				Boolean.toString(host.getProperty(AUDIENCE_VALIDATE, Boolean.class, Boolean.TRUE)));
		host.getPropertySources().addLast(new MapPropertySource(SOURCE_NAME, values));
	}

	/**
	 * The application name as the adapter derives it: the first entry of {@code spring.application.name}.
	 *
	 * @param environment the environment
	 * @return the name, or {@code null} when none is set
	 */
	public static String applicationName(Environment environment) {
		List<String> names = csv(environment.getProperty(APPLICATION_NAME));
		return names.isEmpty() ? null : names.get(0);
	}

	/**
	 * The adapter's allowed-audience key for an application.
	 *
	 * @param applicationName the application name, or {@code null}
	 * @return the suffixed key, or the plain key without a name
	 */
	public static String audienceKey(String applicationName) {
		return applicationName == null ? AUDIENCE : AUDIENCE + "." + applicationName;
	}

	/**
	 * The allowed audience as the adapter resolves it: the application-suffixed key, else the plain key.
	 *
	 * @param environment     the environment
	 * @param applicationName the application name, or {@code null}
	 * @return the audiences, possibly empty
	 */
	public static List<String> audience(Environment environment, String applicationName) {
		String plain = environment.getProperty(AUDIENCE);
		String value = applicationName == null ? plain : environment.getProperty(AUDIENCE + "." + applicationName, plain);
		return csv(value);
	}

	/**
	 * @param value a comma-separated value, or {@code null}
	 * @return its trimmed, non-empty entries
	 */
	public static List<String> csv(String value) {
		if (value == null || value.isBlank()) {
			return List.of();
		}
		return Arrays.stream(value.split(",")).map(String::trim).filter(item -> !item.isEmpty()).toList();
	}

	/**
	 * @param first  the first list
	 * @param second the second list
	 * @return the entries of both, first-seen order, without duplicates
	 */
	public static List<String> union(List<String> first, List<String> second) {
		Set<String> union = new LinkedHashSet<>(first);
		union.addAll(second);
		return new ArrayList<>(union);
	}
}
