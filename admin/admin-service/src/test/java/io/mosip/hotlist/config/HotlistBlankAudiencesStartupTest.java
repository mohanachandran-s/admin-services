package io.mosip.hotlist.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * HOTLIST-INTO-ADMIN FCR-4 (DESIGN section 5, C8): a blank {@code mosip.hotlist.auth.allowed-audiences} stops the
 * start too, since the audience guard would reject every caller of /v1/hotlist. The message names the key and no
 * value. FCR2-1: a list of only commas and blanks (parsed to no entry) is blank as well.
 */
class HotlistBlankAudiencesStartupTest {

	private static final String SECRET = "s3cr3t-value";

	private final HotlistConfigEnvironmentPostProcessor postProcessor = new HotlistConfigEnvironmentPostProcessor();

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", ",", " , ", " ,, , " })
	void blankAudiencesStopTheStart(String blank) {
		Map<String, Object> settings = allKeys();
		settings.put(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, blank);

		IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> postProcessor.postProcessEnvironment(environment(settings), null));

		String message = failure.getMessage();
		assertTrue(message.contains(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES + " is blank"), message);
		assertFalse(message.contains(SECRET), message);
		assertFalse(message.contains("mosip.hotlist.datasource"), message);
	}

	@Test
	void blankAudiencesIgnoredWhenDisabled() {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put(HotlistModuleImportConfig.ENABLED_PROPERTY, "false");
		settings.put(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, "");
		assertDoesNotThrow(() -> postProcessor.postProcessEnvironment(environment(settings), null));
	}

	@Test
	void missingKeysAreStillReportedFirst() {
		Map<String, Object> settings = allKeys();
		settings.remove("mosip.hotlist.topic-to-publish");
		settings.put(HotlistSecurityEnvironmentPostProcessor.ALLOWED_AUDIENCES, "");

		IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> postProcessor.postProcessEnvironment(environment(settings), null));

		assertTrue(failure.getMessage().startsWith("Hotlist settings are missing"), failure.getMessage());
		assertEquals(-1, failure.getMessage().indexOf(" is blank"));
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
