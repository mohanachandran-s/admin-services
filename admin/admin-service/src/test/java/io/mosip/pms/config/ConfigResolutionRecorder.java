/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.util.PlaceholderResolutionException;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

/**
 * Records what every configuration key resolves to, for the admin code and for the PMS code of admin-service
 * (PMS-INTO-ADMIN, CONFIG_DESIGN section 8, batch K0). The frozen record is
 * {@code src/test/resources/golden/config-resolution-before.json}; it holds SHA-256 values, never settings.
 * <p>
 * It starts a real {@link SpringApplication} on the main {@code application*.properties}, so Boot's ConfigData, the
 * Spring Cloud config client and the post-processors of {@code META-INF/spring.factories} build the environment. A
 * loopback config server serves the local stack's files with the source names and order of the real one. The process
 * environment is replaced by fixed values, so the record does not depend on the machine.
 * </p>
 * <p>
 * Views: {@code admin} is the application environment; {@code pms} is {@link PmsCodeEnvironment} ({@code @Value},
 * {@code Environment} and {@code @ConfigurationProperties} of PMS code); {@code resolver} is
 * {@link PmsPropertyResolver} (PMS datasource and self-token client); {@code login} is the environment of the PMS
 * login context. The last two are written only where they differ from {@code pms}.
 * </p>
 * Not part of the suite (the name matches no surefire include). Run it with
 * {@code mvn test -Dtest=ConfigResolutionRecorder -Dconfig.resolution.out=<file>}.
 */
public class ConfigResolutionRecorder {

	/** System property naming the output file. */
	static final String OUTPUT_PROPERTY = "config.resolution.out";

	static final List<String> PROFILES = List.of("default", "default,local");

	static final Path DEPS = Paths.get("..", "local-dev-setup", "deps");

	/** The local stack's config server, recorded in place of the loopback one. */
	private static final String LOCAL_CONFIG_SERVER = "http://localhost:51200/config";

	/** Keys Boot and Spring Cloud compute per process or machine. */
	private static final Set<String> PER_RUN_KEYS = Set.of("spring.application.pid", "spring.cloud.client.hostname",
			"spring.cloud.client.ip-address");

	/** Marker of a value the config server decrypts. */
	private static final String CIPHER = "{cipher}";

	static final Path MAIN_RESOURCES = Paths.get("src", "main", "resources");

	/** Names a cluster injects as environment variables or config-server overrides; no configuration file defines them. */
	static final List<String> INJECTED = List.of("mosip.kernel.syncdata.syncjob.url", "sms.gateway.provider",
			"sms.authkey", "sms.host", "sms.port", "smtp.host", "smtp.username", "smtp.secret", "smtp.port",
			"softhsm.kernel.security.pin", "mosip.auth.client.secret", "mosip.ida.client.secret",
			"mosip.prereg.client.secret", "mosip.reg.client.secret");

	/** Injected names the local profile's own files define, so only the default profile needs them. */
	static final List<String> INJECTED_WITHOUT_LOCAL = List.of("keycloak.external.url", "keycloak.internal.url",
			"mosip.api.internal.host", "mosip.api.public.host", "mosip.admin.host", "db.dbuser.password",
			"mosip.pms.client.secret", "mosip.admin.client.secret", "mosip.regproc.client.secret",
			"keycloak.admin.password", "spring_config_url_env", "active_profile_env", "spring_config_label_env");

	/** The frozen record of batch K0: the resolution before the PMS settings moved into admin's files. */
	static final Path BEFORE = Paths.get("src", "test", "resources", "golden", "config-resolution-before.json");

	/** An application without beans: only its environment is of interest. */
	@Configuration(proxyBeanMethods = false)
	static class NoBeans {
	}

	@Test
	public void recordResolution() throws IOException {
		Map<String, Map<String, Map<String, String>>> before = before();
		Map<String, Map<String, Map<String, String>>> record = new LinkedHashMap<>();
		for (String profiles : PROFILES) {
			Set<String> recorded = before.get(profiles).keySet();
			Map<String, Map<String, String>> first = resolve(profiles, recorded);
			assertEquals("the record must not depend on the run", first, resolve(profiles, recorded));
			assertTrue(first.keySet().containsAll(recorded));
			record.put(profiles, first);
		}
		Path out = Paths.get(System.getProperty(OUTPUT_PROPERTY, "target/config-resolution.json"));
		Files.writeString(out, toJson(record), StandardCharsets.UTF_8);
	}

	/** The frozen record: per profiles, per key, the value of each view. */
	static Map<String, Map<String, Map<String, String>>> before() throws IOException {
		return new ObjectMapper().readValue(BEFORE.toFile(), new TypeReference<>() {
		});
	}

	/**
	 * @param profiles the active profiles
	 * @param extra    keys to record besides those the configuration defines
	 * @return per key, the recorded value of each view
	 */
	static Map<String, Map<String, String>> resolve(String profiles, Set<String> extra) throws IOException {
		HttpServer configServer = startConfigServer();
		String uri = "http://127.0.0.1:" + configServer.getAddress().getPort();
		try (ConfigurableApplicationContext context = application(profiles, uri).run()) {
			ConfigurableEnvironment admin = context.getEnvironment();
			PmsCodeEnvironment pms = PmsCodeEnvironment.of(admin);
			PropertyResolver resolver = PmsPropertyResolver.select(admin);
			ConfigurableEnvironment login = PmsLoginContextConfig.loginEnvironment(admin);
			Set<String> keys = new TreeSet<>(extra);
			for (ConfigurableEnvironment environment : List.of(admin, pms, login)) {
				keys.addAll(configuredKeys(environment));
			}
			keys.removeAll(PER_RUN_KEYS);
			Map<String, Map<String, String>> record = new TreeMap<>();
			for (String key : keys) {
				Map<String, String> views = new LinkedHashMap<>();
				views.put("admin", value(admin, key, uri));
				String pmsValue = value(pms, key, uri);
				views.put("pms", pmsValue);
				putIfOther(views, "resolver", value(resolver, key, uri), pmsValue);
				putIfOther(views, "login", value(login, key, uri), pmsValue);
				record.put(key, views);
			}
			return record;
		} finally {
			configServer.stop(0);
		}
	}

	private static SpringApplication application(String profiles, String configServerUri) {
		StandardEnvironment environment = new StandardEnvironment();
		MutablePropertySources sources = environment.getPropertySources();
		Map<String, Object> systemProperties = new LinkedHashMap<>();
		systemProperties.put("spring.profiles.active", profiles);
		systemProperties.put("spring.cloud.config.uri", configServerUri);
		systemProperties.put("spring.cloud.config.label", "master");
		// the main files: the test classpath has files of the same names
		systemProperties.put("spring.config.location", MAIN_RESOURCES.toUri().toString());
		sources.replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, new MapPropertySource(
				StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, systemProperties));
		Map<String, Object> injected = new LinkedHashMap<>();
		INJECTED.forEach(name -> injected.put(name, "injected-" + name));
		if (!profiles.contains("local")) {
			INJECTED_WITHOUT_LOCAL.forEach(name -> injected.put(name, "injected-" + name));
		}
		sources.replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, new SystemEnvironmentPropertySource(
				StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, injected));
		SpringApplication application = new SpringApplication(NoBeans.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		application.setEnvironment(environment);
		return application;
	}

	private static Set<String> configuredKeys(ConfigurableEnvironment environment) {
		Set<String> keys = new TreeSet<>();
		for (PropertySource<?> source : environment.getPropertySources()) {
			boolean process = StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME.equals(source.getName())
					|| StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME.equals(source.getName());
			if (!process && source instanceof EnumerablePropertySource<?> enumerable) {
				keys.addAll(Arrays.asList(enumerable.getPropertyNames()));
			}
		}
		return keys;
	}

	private static void putIfOther(Map<String, String> views, String view, String value, String pmsValue) {
		if (!Objects.equals(value, pmsValue)) {
			views.put(view, value);
		}
	}

	/** SHA-256 of the resolved value, {@code null} for an absent key, or the name of the missing placeholder. */
	private static String value(PropertyResolver view, String key, String configServerUri) {
		String value;
		try {
			value = view.getProperty(key);
		} catch (PlaceholderResolutionException unresolvable) {
			return "unresolvable:" + unresolvable.getPlaceholder();
		}
		// the loopback port changes with every run
		return value == null ? null : sha256(value.replace(configServerUri, LOCAL_CONFIG_SERVER));
	}

	static String sha256(String value) {
		try {
			return HexFormat.of()
					.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** One line per key, so that a difference between two records reads as a line. */
	private static String toJson(Map<String, Map<String, Map<String, String>>> record) throws IOException {
		ObjectMapper mapper = new ObjectMapper();
		List<String> profiles = new ArrayList<>();
		for (Map.Entry<String, Map<String, Map<String, String>>> profile : record.entrySet()) {
			List<String> lines = new ArrayList<>();
			for (Map.Entry<String, Map<String, String>> key : profile.getValue().entrySet()) {
				lines.add(mapper.writeValueAsString(key.getKey()) + ":" + mapper.writeValueAsString(key.getValue()));
			}
			profiles.add(mapper.writeValueAsString(profile.getKey()) + ":{\n" + String.join(",\n", lines) + "\n}");
		}
		return "{\n" + String.join(",\n", profiles) + "\n}\n";
	}

	/**
	 * Serves {@code /{names}/{profiles}/{label}} as the local stack's config server does: per profile from the last
	 * to the first, and per name from the last to the first, with {@code application} always last.
	 */
	private static HttpServer startConfigServer() throws IOException {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			byte[] body = environmentJson(exchange.getRequestURI().getPath()).getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
		return server;
	}

	private static String environmentJson(String path) throws IOException {
		String[] parts = path.split("/");
		Set<String> names = new TreeSet<>(Arrays.asList(parts[1].split(",")));
		names.remove("application");
		// admin, kernel: "application,kernel,admin" reversed, as the real server orders them
		List<String> ordered = new ArrayList<>(names);
		ordered.add("application");
		List<String> profiles = Arrays.asList(parts[2].split(","));
		List<Map<String, Object>> propertySources = new ArrayList<>();
		for (int i = profiles.size() - 1; i >= 0; i--) {
			for (String name : ordered) {
				String file = name + "-" + profiles.get(i) + ".properties";
				addSource(propertySources, "/mosip-config/", DEPS.resolve("mosip-config").resolve(file));
			}
		}
		Map<String, Object> environment = new LinkedHashMap<>();
		environment.put("name", parts[1]);
		environment.put("profiles", List.of(parts[2]));
		environment.put("label", parts.length > 3 ? parts[3] : null);
		environment.put("propertySources", propertySources);
		return new ObjectMapper().writeValueAsString(environment);
	}

	private static void addSource(List<Map<String, Object>> sources, String directory, Path file) throws IOException {
		if (Files.exists(file)) {
			Map<String, String> source = load(file);
			// the local config server has no key: it serves an encrypted value without its marker, as text
			source.replaceAll((key, value) -> value.startsWith(CIPHER) ? value.substring(CIPHER.length()) : value);
			sources.add(Map.of("name", "file:" + directory + file.getFileName(), "source", source));
		}
	}

	static Map<String, String> load(Path file) throws IOException {
		Properties properties = new Properties();
		try (InputStream in = Files.newInputStream(file)) {
			properties.load(in);
		}
		Map<String, String> map = new TreeMap<>();
		properties.stringPropertyNames().forEach(key -> map.put(key, properties.getProperty(key)));
		return map;
	}
}
