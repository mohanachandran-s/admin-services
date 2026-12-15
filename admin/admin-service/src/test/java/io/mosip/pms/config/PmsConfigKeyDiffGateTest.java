/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;
import org.springframework.asm.AnnotationVisitor;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.FieldVisitor;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.SpringAsmInfo;
import org.springframework.asm.Type;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.scheduling.annotation.Scheduled;

import io.mosip.hotlist.config.HotlistConfigEnvironmentPostProcessor;
import io.mosip.hotlist.config.HotlistSecurityEnvironmentPostProcessor;
import io.mosip.mergedadmin.security.AdminAudienceCapture;

/**
 * The key gate of admin-service's one configuration (CONFIG_DESIGN section 7.4, AC-3). It compares what every
 * configuration key resolves to now, on the main {@code application*.properties} and the local stack's config-server
 * files, with the frozen record of the resolution before the partner-management settings moved into
 * {@code admin-default.properties} (see {@link ConfigResolutionRecorder}; the record holds SHA-256 values only):
 * <ul>
 * <li>admin: no key changed, and nothing is new but prefixed settings;</li>
 * <li>PMS: every key resolves as before in each of PMS's three views, except {@link #NOT_READ_BY_PMS} and
 * {@link #SAME_AS_CODE_DEFAULT};</li>
 * <li>the {@code pms.} names are the decided ones and clash with no other key.</li>
 * </ul>
 */
public class PmsConfigKeyDiffGateTest {

	private static final String EPP_KEY = EnvironmentPostProcessor.class.getName();

	private static final Path STACK_CONFIG = ConfigResolutionRecorder.DEPS.resolve("mosip-config");

	private static final Path MAIN_CONFIG = ConfigResolutionRecorder.MAIN_RESOURCES.resolve("application.properties");

	/** The test file that hides the main {@code application.properties} from the tests. */
	private static final Path TEST_CONFIG = Paths.get("src", "test", "resources", "application.properties");

	/** Prefixed because admin must not see the name at all; no start check, as they are optional in PMS. */
	private static final List<String> HIDDEN_FROM_ADMIN = List.of("javax.persistence.jdbc.schema",
			"javax.persistence.jdbc.driverClassName", "javax.persistence.jdbc.username",
			"javax.persistence.jdbc.uinHashTable", "javax.persistence.jdbc.uinEncryptTable",
			"spring.datasource.initialization-mode");

	/** Prefixed settings of the main {@code application.properties}. */
	private static final List<String> PREFIXED_IN_JAR = List.of("spring.application.name", "auth.jwt.expiry");

	/**
	 * Required prefixed settings that no base configuration set (both standalone services used the code default):
	 * PMS's view now has them under the plain name, with that default's value. Security review F4.
	 */
	private static final Map<String, String> NEW_FOR_PMS_AT_CODE_DEFAULT = Map
			.of("auth.server.admin.audience.claim.validate", "true");

	/** Settings whose ordinary name starts with {@code pms.}. */
	private static final Set<String> ORDINARY_NAMES = Set.of("pms.cert.service.token.request.issuerUrl",
			"pms.cert.service.token.request.clientId", "pms.certs.datashare.policyId",
			"pms.certs.datashare.subscriberId", "pms.notifications-schedule.init-delay",
			"pms.notifications-schedule.fixed-rate");

	/** Prefixed keys the container also reads, from the application environment, with the same outcome as before. */
	private static final Set<String> SAME_FOR_CONTAINER = Set.of("javax.persistence.jdbc.url",
			"mosip.security.csrf-enable");

	/**
	 * Prefixed keys that give admin and PMS the same value on this stack: the first four through other placeholders,
	 * the last because {@link PmsSecurityEnvironmentPostProcessor} switches CSRF on for the application (per path).
	 */
	private static final Set<String> SAME_VALUE_AS_ADMIN = Set.of("mosip.iam.admin-url", "mosip.iam.open-id-url",
			"mosip.iam.realm.operations.base-url", "javax.persistence.jdbc.password", "mosip.security.csrf-enable");

	/**
	 * Keys no PMS class reads, whose value for PMS is admin's now. Before, PMS had application-default's value, as its
	 * own configuration ranked above admin's.
	 */
	private static final Set<String> NOT_READ_BY_PMS = Set.of("mosip.kernel.xsdfile", "objectstore.adapter.name",
			"object.store.base.location", "packet.manager.account.name",
			// local profile only: services admin alone calls, set in application-local.properties
			"mosip.idrepo.identity.url", "mosip.digitalcard.service.url", "mosip.packet.receiver.url",
			"mosip.regproc.status.service.url", "mosip.regproc.transaction.service.url", "DIGITAL_CARD_STATUS_URL",
			"LOST_RID_API", "RETRIEVE_IDENTITY_API", "idrepo.api.getuindetails",
			"mosip.admin.packetupload.packetsync.url", "mosip.admin.uinmgmt.uin-detail-search",
			"mosip.kernel.packet-reciever-api-url", "mosip.kernel.packet-status-update-url");

	/**
	 * Keys PMS's own configuration lacked, so that the PMS datasource or login used the default in its code. They are
	 * visible to it now and must have that same value.
	 */
	private static final Map<String, String> SAME_AS_CODE_DEFAULT = Map.of("auth.jwt.expiry", "1800000",
			"auth.token.header", "Authorization", "hibernate.current_session_context_class", "jta");

	/**
	 * Admin keys the hotlist module added (HOTLIST-INTO-ADMIN), recorded in the frozen record with their value now: the
	 * required hotlist settings (C8), admin's captured audience and the hotlist audience rule (DESIGN 4a.2). The hotlist
	 * no-auth paths are new {@code mosip.global.end-points} entries ({@link #GLOBAL_END_POINT}).
	 */
	private static final Set<String> HOTLIST_DECIDED = hotlistDecided();

	/** Name prefixes of the hotlist settings; no other key of the record may carry them. */
	private static final List<String> HOTLIST_PREFIXES = List.of("mosip.hotlist.", "mosip.role.admin.hotlist.",
			HotlistSecurityEnvironmentPostProcessor.GUARD_PREFIX);

	/** An entry of the application's no-auth list. */
	private static final Pattern GLOBAL_END_POINT = Pattern.compile("mosip\\.global\\.end-points\\[\\d+\\]");

	/** Keys the PMS datasource configuration reads. */
	private static final List<String> DATASOURCE_PREFIXES = List.of("javax.persistence.jdbc.", "hikari.", "hibernate.");

	/** Descriptor of {@link Value} in a class file. */
	private static final String VALUE_DESCRIPTOR = Type.getDescriptor(Value.class);

	private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^:}$#{]+)");

	@Test
	public void adminSpringFactoriesRegistersThePostProcessorUnderTheBoot4Key() throws IOException {
		assertTrue(EnvironmentPostProcessor.class.isAssignableFrom(PmsConfigEnvironmentPostProcessor.class));
		boolean registered = false;
		Enumeration<URL> resources = getClass().getClassLoader().getResources("META-INF/spring.factories");
		while (resources.hasMoreElements()) {
			Properties factories = PropertiesLoaderUtils.loadProperties(new org.springframework.core.io.UrlResource(
					resources.nextElement()));
			String value = factories.getProperty(EPP_KEY, "");
			registered |= Arrays.stream(value.split(",")).map(String::trim)
					.anyMatch(PmsConfigEnvironmentPostProcessor.class.getName()::equals);
		}
		assertTrue("admin META-INF/spring.factories must register the PMS post-processor under " + EPP_KEY,
				registered);
	}

	@Test
	public void adminKeysAreUnchangedByThePmsConfig() throws Exception {
		for (String profiles : ConfigResolutionRecorder.PROFILES) {
			Map<String, Map<String, String>> before = ConfigResolutionRecorder.before().get(profiles);
			Map<String, Map<String, String>> now = ConfigResolutionRecorder.resolve(profiles, before.keySet());
			assertTrue(profiles, before.size() > 1400);
			Map<String, String> changed = new TreeMap<>();
			before.forEach((key, views) -> {
				if (!Objects.equals(views.get("admin"), now.get(key).get("admin"))) {
					changed.put(key, views.get("admin") + " -> " + now.get(key).get("admin"));
				}
			});
			assertTrue(profiles + ": admin keys changed by the PMS config: " + changed, changed.isEmpty());
			Set<String> added = new TreeSet<>(now.keySet());
			added.removeAll(before.keySet());
			added.removeIf(key -> key.startsWith(PmsCodeEnvironment.PREFIX));
			// PMS's view also serves the six ordinary names without their prefix; nothing has or reads those
			Set<String> expectedNew = new TreeSet<>(ORDINARY_NAMES);
			expectedNew.addAll(prefixed(NEW_FOR_PMS_AT_CODE_DEFAULT.keySet()));
			assertEquals(profiles + ": new names without the prefix", expectedNew, prefixed(added));
			for (String key : added) {
				assertNull(key + " is new for admin", now.get(key).get("admin"));
			}
			NEW_FOR_PMS_AT_CODE_DEFAULT.forEach((key, codeDefault) -> assertEquals(profiles + ": " + key,
					ConfigResolutionRecorder.sha256(codeDefault), now.get(key).get("pms")));
			assertHotlistKeysDecided(profiles, before.keySet(), now);
		}
	}

	/**
	 * The record holds exactly the decided hotlist keys, PMS sees admin's value of them, and the no-auth list has the
	 * hotlist paths.
	 */
	private static void assertHotlistKeysDecided(String profiles, Set<String> recorded,
			Map<String, Map<String, String>> now) {
		assertTrue(profiles + ": decided hotlist keys in the record", recorded.containsAll(HOTLIST_DECIDED));
		Set<String> undecided = new TreeSet<>(recorded);
		undecided.removeIf(key -> HOTLIST_PREFIXES.stream().noneMatch(key::startsWith));
		undecided.removeAll(HOTLIST_DECIDED);
		assertEquals(profiles + ": hotlist keys that are not decided ones", Set.of(), undecided);
		for (String key : HOTLIST_DECIDED) {
			assertNotNull(profiles + ": " + key, now.get(key).get("admin"));
			assertEquals(profiles + ": " + key, now.get(key).get("admin"), now.get(key).get("pms"));
		}
		Set<String> endPoints = new TreeSet<>();
		now.forEach((key, views) -> {
			if (GLOBAL_END_POINT.matcher(key).matches()) {
				endPoints.add(views.get("admin"));
			}
		});
		for (String path : HotlistSecurityEnvironmentPostProcessor.NO_AUTH_END_POINTS) {
			assertTrue(profiles + ": no-auth path " + path, endPoints.contains(ConfigResolutionRecorder.sha256(path)));
		}
	}

	private static Set<String> hotlistDecided() {
		Set<String> keys = new TreeSet<>(HotlistConfigEnvironmentPostProcessor.REQUIRED_KEYS);
		keys.addAll(List.of(AdminAudienceCapture.ADMIN_AUDIENCE, AdminAudienceCapture.ADMIN_AUDIENCE_VALIDATE,
				HotlistSecurityEnvironmentPostProcessor.GUARD_ENABLED, HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE,
				HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE_VALIDATE));
		return keys;
	}

	@Test
	public void pmsKeysResolveAsBefore() throws Exception {
		Set<String> readByPms = valueKeys(className -> !PmsModuleScanFilter.isMergedWiring(className), "io.mosip.pms");
		assertFalse(readByPms.isEmpty());
		for (String profiles : ConfigResolutionRecorder.PROFILES) {
			Map<String, Map<String, String>> before = ConfigResolutionRecorder.before().get(profiles);
			Map<String, Map<String, String>> now = ConfigResolutionRecorder.resolve(profiles, before.keySet());
			for (String view : List.of("pms", "resolver", "login")) {
				Map<String, String> differs = new TreeMap<>();
				before.forEach((key, views) -> {
					String expected = views.containsKey(view) ? views.get(view) : views.get("pms");
					Map<String, String> viewsNow = now.get(key);
					assertFalse(key + ": the PMS views are one now", viewsNow.containsKey("resolver")
							|| viewsNow.containsKey("login"));
					String actual = viewsNow.get("pms");
					if (Objects.equals(expected, actual) || NOT_READ_BY_PMS.contains(key)) {
						return;
					}
					if (SAME_AS_CODE_DEFAULT.containsKey(key)) {
						assertEquals(key, ConfigResolutionRecorder.sha256(SAME_AS_CODE_DEFAULT.get(key)), actual);
					} else if (!"pms".equals(view) && hadNoValue(expected)) {
						// the narrower views did not know the key at all; the datasource must not depend on it
						assertTrue(key, DATASOURCE_PREFIXES.stream().noneMatch(key::startsWith));
					} else {
						differs.put(key, expected + " -> " + actual);
					}
				});
				assertTrue(profiles + ", " + view + ": PMS reads another value: " + differs, differs.isEmpty());
			}
		}
		Set<String> read = new TreeSet<>(NOT_READ_BY_PMS);
		read.retainAll(readByPms);
		assertEquals("exceptions PMS code reads", Set.of(), read);
	}

	/** An absent key, or one whose value could not be resolved. */
	private static boolean hadNoValue(String recorded) {
		return recorded == null || recorded.startsWith("unresolvable:");
	}

	@Test
	public void everyPrefixedKeyIsADecidedOneAndKeptOutOfTheAdminEnvironment() throws Exception {
		Map<String, String> main = ConfigResolutionRecorder.load(MAIN_CONFIG);
		Map<String, String> adminDefault = ConfigResolutionRecorder.load(STACK_CONFIG.resolve("admin-default.properties"));
		Set<String> decided = new TreeSet<>(PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS);
		decided.addAll(HIDDEN_FROM_ADMIN);
		assertTrue("required and hidden keys are in admin-default", adminDefault.keySet().containsAll(prefixed(decided)));
		decided.addAll(PREFIXED_IN_JAR);
		assertEquals(33, decided.size());
		assertTrue(main.keySet().containsAll(prefixed(PREFIXED_IN_JAR)));

		// every "pms." name is a decided prefixed key or one of the six ordinary names ...
		Set<String> defined = new TreeSet<>(main.keySet());
		for (String file : List.of("admin", "kernel", "application")) {
			defined.addAll(ConfigResolutionRecorder.load(STACK_CONFIG.resolve(file + "-default.properties")).keySet());
		}
		Set<String> withPrefix = new TreeSet<>(defined);
		withPrefix.removeIf(key -> !key.startsWith(PmsCodeEnvironment.PREFIX));
		Set<String> expected = new TreeSet<>(prefixed(decided));
		expected.addAll(ORDINARY_NAMES);
		assertEquals(expected, withPrefix);
		// ... and an ordinary name never answers for another existing key, in a file or in PMS code
		defined.addAll(valueKeys(className -> true, "io.mosip.pms"));
		for (String name : ORDINARY_NAMES) {
			String plain = name.substring(PmsCodeEnvironment.PREFIX.length());
			assertFalse(name + " would replace " + plain + " for PMS", defined.contains(plain));
			assertFalse(defined.contains(PmsCodeEnvironment.PREFIX + name));
		}

		Map<String, Map<String, String>> now = ConfigResolutionRecorder.resolve("default", prefixed(decided));
		for (String key : decided) {
			String pmsValue = now.get(key).get("pms");
			assertNotNull(key, pmsValue);
			assertEquals(key, now.get(PmsCodeEnvironment.PREFIX + key).get("pms"), pmsValue);
			if (HIDDEN_FROM_ADMIN.contains(key)) {
				assertNull(key, now.get(key).get("admin"));
			} else if (SAME_VALUE_AS_ADMIN.contains(key)) {
				assertEquals(key, pmsValue, now.get(key).get("admin"));
			} else {
				assertNotEquals(key, pmsValue, now.get(key).get("admin"));
			}
		}

		Set<String> containerKeys = containerKeys();
		assertTrue(containerKeys.toString(), containerKeys.contains("mosip.auth.adapter.impl.basepackage"));
		containerKeys.retainAll(decided);
		containerKeys.removeAll(SAME_FOR_CONTAINER);
		assertEquals("prefixed keys the container resolves under the plain name", Set.of(), containerKeys);

		// the test file hides the main file, so it repeats the partner management settings of the jar
		Set<String> moduleKeys = new TreeSet<>(PmsModuleConfigurationTest.moduleProperties().stringPropertyNames());
		moduleKeys.addAll(prefixed(PREFIXED_IN_JAR));
		Map<String, String> test = ConfigResolutionRecorder.load(TEST_CONFIG);
		Set<String> other = new TreeSet<>();
		for (String key : moduleKeys) {
			if (!Objects.equals(main.get(key), test.get(key))) {
				other.add(key);
			}
		}
		assertEquals(TEST_CONFIG + " lacks or changes module keys", Set.of(), other);
		assertTrue(TEST_CONFIG.toString(), test.keySet().containsAll(moduleKeys));
		assertTrue(TEST_CONFIG.toString(),
				test.keySet().containsAll(prefixed(PmsConfigEnvironmentPostProcessor.REQUIRED_KEYS)));
	}

	private static Set<String> prefixed(Iterable<String> keys) {
		Set<String> prefixed = new TreeSet<>();
		keys.forEach(key -> prefixed.add(PmsCodeEnvironment.PREFIX + key));
		return prefixed;
	}

	/** The keys the container resolves for PMS classes: conditions, schedules and component scans. */
	private static Set<String> containerKeys() throws IOException {
		Set<String> keys = new TreeSet<>();
		for (BeanDefinition definition : allClasses().findCandidateComponents("io.mosip.pms")) {
			AnnotationMetadata type = ((AnnotatedBeanDefinition) definition).getMetadata();
			addContainerKeys(keys, type);
			type.getDeclaredMethods().forEach(method -> addContainerKeys(keys, method));
		}
		return keys;
	}

	private static void addContainerKeys(Set<String> keys, AnnotatedTypeMetadata element) {
		element.getAnnotations().stream(ConditionalOnProperty.class).forEach(condition -> {
			String prefix = condition.getString("prefix");
			String start = prefix.isEmpty() || prefix.endsWith(".") ? prefix : prefix + ".";
			for (String attribute : List.of("name", "value")) {
				Arrays.stream(condition.getStringArray(attribute)).forEach(name -> keys.add(start + name));
			}
		});
		element.getAnnotations().stream(Scheduled.class).forEach(schedule -> {
			for (String attribute : List.of("cron", "fixedDelayString", "fixedRateString", "initialDelayString")) {
				addKeys(keys, schedule.getString(attribute));
			}
		});
		element.getAnnotations().stream(ComponentScan.class)
				.forEach(scan -> Arrays.stream(scan.getStringArray("basePackages")).forEach(value -> addKeys(keys, value)));
	}

	/** A scanner that finds every class. */
	private static ClassPathScanningCandidateComponentProvider allClasses() {
		ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
			@Override
			protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
				return true;
			}
		};
		scanner.addIncludeFilter((reader, factory) -> true);
		return scanner;
	}

	/**
	 * Placeholder keys of every {@code @Value} on fields, methods and method and constructor parameters
	 * of the classes the scanner finds under the packages, read from their class files (ASM) through the
	 * scanner's {@link MetadataReaderFactory}, so no class is loaded and a type missing from the test
	 * classpath (the kernel auth adapter) cannot fail the scan. Only the classes whose binary name the filter accepts.
	 */
	private static Set<String> valueKeys(Predicate<String> classes, String... basePackages) throws IOException {
		ClassPathScanningCandidateComponentProvider scanner = allClasses();
		MetadataReaderFactory classFiles = scanner.getMetadataReaderFactory();
		Set<String> keys = new TreeSet<>();
		for (String basePackage : basePackages) {
			for (BeanDefinition definition : scanner.findCandidateComponents(basePackage)) {
				if (!classes.test(definition.getBeanClassName())) {
					continue;
				}
				Resource classFile = classFiles.getMetadataReader(definition.getBeanClassName()).getResource();
				try (InputStream in = classFile.getInputStream()) {
					new ClassReader(in).accept(new ValueKeyCollector(keys),
							ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
				}
			}
		}
		return keys;
	}

	/** Adds the placeholder keys of the {@code @Value} annotations of one class file. */
	private static final class ValueKeyCollector extends ClassVisitor {

		private final Set<String> keys;

		ValueKeyCollector(Set<String> keys) {
			super(SpringAsmInfo.ASM_VERSION);
			this.keys = keys;
		}

		@Override
		public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
			return new FieldVisitor(SpringAsmInfo.ASM_VERSION) {
				@Override
				public AnnotationVisitor visitAnnotation(String annotation, boolean visible) {
					return valueVisitor(annotation);
				}
			};
		}

		@Override
		public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
				String[] exceptions) {
			return new MethodVisitor(SpringAsmInfo.ASM_VERSION) {
				@Override
				public AnnotationVisitor visitAnnotation(String annotation, boolean visible) {
					return valueVisitor(annotation);
				}

				@Override
				public AnnotationVisitor visitParameterAnnotation(int parameter, String annotation, boolean visible) {
					return valueVisitor(annotation);
				}
			};
		}

		private AnnotationVisitor valueVisitor(String annotation) {
			if (!VALUE_DESCRIPTOR.equals(annotation)) {
				return null;
			}
			return new AnnotationVisitor(SpringAsmInfo.ASM_VERSION) {
				@Override
				public void visit(String name, Object value) {
					if ("value".equals(name)) {
						addKeys(keys, (String) value);
					}
				}
			};
		}
	}

	private static void addKeys(Set<String> keys, String value) {
		Matcher matcher = PLACEHOLDER.matcher(value);
		while (matcher.find()) {
			keys.add(matcher.group(1).trim());
		}
	}
}
