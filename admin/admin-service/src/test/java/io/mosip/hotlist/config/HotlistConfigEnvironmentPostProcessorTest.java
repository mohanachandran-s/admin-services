package io.mosip.hotlist.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * HOTLIST-INTO-ADMIN batch D (DESIGN section 5, C8): the start stops when a required hotlist setting is missing, and
 * names the missing keys without any value.
 */
class HotlistConfigEnvironmentPostProcessorTest {

	private static final String SECRET = "s3cr3t-value";

	private final HotlistConfigEnvironmentPostProcessor postProcessor = new HotlistConfigEnvironmentPostProcessor();

	@Test
	void missingKeysNamedNoValues() {
		Map<String, Object> settings = allKeys();
		settings.remove("mosip.hotlist.datasource.url");
		settings.remove(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES);

		IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> postProcessor.postProcessEnvironment(environment(settings), null));

		String message = failure.getMessage();
		assertTrue(message.contains("mosip.hotlist.datasource.url, mosip.hotlist.auth.allowed-audiences"), message);
		assertFalse(message.contains("mosip.hotlist.datasource.password"), message);
		assertFalse(message.contains(SECRET), message);
	}

	@Test
	void skippedWhenDisabled() {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put(HotlistModuleImportConfig.ENABLED_PROPERTY, "false");
		assertDoesNotThrow(() -> postProcessor.postProcessEnvironment(environment(settings), null));
	}

	@Test
	void enabledByDefault() {
		assertThrows(IllegalStateException.class,
				() -> postProcessor.postProcessEnvironment(environment(new LinkedHashMap<>()), null));
	}

	@Test
	void allPresentPasses() {
		assertDoesNotThrow(() -> postProcessor.postProcessEnvironment(environment(allKeys()), null));
	}

	private static Map<String, Object> allKeys() {
		Map<String, Object> settings = new LinkedHashMap<>();
		HotlistConfigEnvironmentPostProcessor.REQUIRED_KEYS.forEach(key -> settings.put(key, SECRET));
		return settings;
	}

	private static StandardEnvironment environment(Map<String, Object> properties) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
		return environment;
	}
}
