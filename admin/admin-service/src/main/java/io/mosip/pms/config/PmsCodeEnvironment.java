/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Spliterator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.AbstractEnvironment;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.util.PlaceholderResolutionException;
import org.springframework.util.PropertyPlaceholderHelper;
import org.springframework.util.SystemPropertyUtils;

/**
 * The Environment PMS code sees in admin-service (CONFIG_DESIGN sections 2 and 4). admin-service has one
 * configuration; a setting whose partner-management value must stay separate from admin's carries the prefix
 * {@value #PREFIX}. A lookup of {@code <key>}, and of every placeholder inside its value, answers with the first
 * match of:
 * <ol>
 * <li>{@code pms.<key>} from any source of the application environment, in that environment's order;</li>
 * <li>{@code <key>} from the application environment.</li>
 * </ol>
 * <p>
 * Admin, masterdata, Boot and the libraries read the application environment and so never see a prefixed value under
 * its plain name. Relaxed names work as in the application environment (Boot's configuration property sources are
 * attached). Every lookup reads the application environment's sources as they are at that moment, so a source that
 * {@code /actuator/refresh} replaces or adds is seen by PMS as by admin, as standalone PMS saw its own refresh.
 * </p>
 */
public final class PmsCodeEnvironment extends AbstractEnvironment {

	/** Marks a setting that only PMS reads, before the plain key. */
	public static final String PREFIX = "pms.";

	/** Name of the source that serves the prefixed settings under their plain names. */
	public static final String PREFIX_SOURCE = "pmsPrefixed";

	/** Name Boot gives the attached configuration property sources. */
	static final String ATTACHED_SOURCE = "configurationProperties";

	private final ConfigurableEnvironment host;

	private final PrefixedPropertySource prefixed;

	private PmsCodeEnvironment(ConfigurableEnvironment host, PrefixedPropertySource prefixed) {
		super(new HostFollowingPropertySources(host));
		this.host = host;
		this.prefixed = prefixed;
		MutablePropertySources sources = getPropertySources();
		sources.addFirst(prefixed);
		ConfigurationPropertySources.attach(this);
		// above the attached sources: they know a prefixed environment variable (PMS_...) only by its plain name
		sources.remove(PREFIX_SOURCE);
		sources.addFirst(prefixed);
		setConversionService(host.getConversionService());
		setDefaultProfiles(host.getDefaultProfiles());
		setActiveProfiles(host.getActiveProfiles());
	}

	/**
	 * @param host the application environment
	 * @return the PMS view of it, or {@code null} when it defines no prefixed setting
	 */
	public static PmsCodeEnvironment of(ConfigurableEnvironment host) {
		PrefixedPropertySource prefixed = new PrefixedPropertySource(host);
		return prefixed.getPropertyNames().length == 0 ? null : new PmsCodeEnvironment(host, prefixed);
	}

	/**
	 * @return the application environment this Environment is a view of
	 */
	public ConfigurableEnvironment getHost() {
		return host;
	}

	/**
	 * @param expression an expression with placeholders
	 * @return {@code true} when a placeholder of it, or of a value it leads to, names a setting that has a
	 *         {@value #PREFIX} entry: the application environment may then hold admin's value of it
	 */
	boolean readsPrefixedSetting(String expression) {
		AtomicBoolean found = new AtomicBoolean();
		// lenient, so that the keys after an unresolvable placeholder are looked at too
		PropertyPlaceholderHelper helper = new PropertyPlaceholderHelper(SystemPropertyUtils.PLACEHOLDER_PREFIX,
				SystemPropertyUtils.PLACEHOLDER_SUFFIX, SystemPropertyUtils.VALUE_SEPARATOR,
				SystemPropertyUtils.ESCAPE_CHARACTER, true);
		try {
			helper.replacePlaceholders(expression, key -> {
				if (isPrefixed(key)) {
					found.set(true);
				}
				return rawValue(key);
			});
		} catch (PlaceholderResolutionException circular) {
			// without a prefixed setting the application environment has the same circular reference and fails too
			return found.get();
		}
		return found.get();
	}

	private boolean isPrefixed(String key) {
		if (prefixed.getProperty(key) != null) {
			return true;
		}
		// relaxed names, as the attached sources resolve them
		ConfigurationPropertySource relaxed = ConfigurationPropertySource.from(prefixed);
		return relaxed != null && ConfigurationPropertyName.isValid(key)
				&& relaxed.getConfigurationProperty(ConfigurationPropertyName.of(key)) != null;
	}

	private String rawValue(String key) {
		for (PropertySource<?> source : getPropertySources()) {
			Object value = source.getProperty(key);
			if (value != null) {
				return value.toString();
			}
		}
		return null;
	}

	private static List<PropertySource<?>> hostSources(ConfigurableEnvironment host) {
		return host.getPropertySources().stream().filter(source -> !ATTACHED_SOURCE.equals(source.getName())).toList();
	}

	/**
	 * The sources of this Environment: its own ({@value #PREFIX_SOURCE} and the attached configuration property
	 * sources, kept in this list), then the application environment's current sources without its attached ones.
	 * Only this Environment's own sources can be added or removed here; the application's are read, never copied.
	 */
	static final class HostFollowingPropertySources extends MutablePropertySources {

		private final ConfigurableEnvironment host;

		HostFollowingPropertySources(ConfigurableEnvironment host) {
			this.host = host;
		}

		private List<PropertySource<?>> all() {
			List<PropertySource<?>> all = new ArrayList<>(super.stream().toList());
			all.addAll(hostSources(host));
			return all;
		}

		@Override
		public Iterator<PropertySource<?>> iterator() {
			return all().iterator();
		}

		@Override
		public Spliterator<PropertySource<?>> spliterator() {
			return all().spliterator();
		}

		@Override
		public Stream<PropertySource<?>> stream() {
			return all().stream();
		}

		@Override
		public boolean contains(String name) {
			return get(name) != null;
		}

		@Override
		public PropertySource<?> get(String name) {
			for (PropertySource<?> source : all()) {
				if (source.getName().equals(name)) {
					return source;
				}
			}
			return null;
		}

		@Override
		public int size() {
			return all().size();
		}

		@Override
		public String toString() {
			return all().toString();
		}
	}

	/**
	 * Serves {@code pms.<key>} of the application environment's current sources as {@code <key>}. Its {@code source}
	 * object is a supplier of those sources, never the environment: Boot replaces a source whose {@code source} is an
	 * environment by that environment's own sources, and PMS would then read admin's values.
	 */
	private static final class PrefixedPropertySource
			extends EnumerablePropertySource<Supplier<List<PropertySource<?>>>> {

		/** The sources the names were last collected from, compared by identity, and those names. */
		private volatile NamesSnapshot names = new NamesSnapshot(List.of(), new String[0]);

		PrefixedPropertySource(ConfigurableEnvironment host) {
			super(PREFIX_SOURCE, () -> hostSources(host));
		}

		@Override
		public String[] getPropertyNames() {
			List<PropertySource<?>> sources = getSource().get();
			NamesSnapshot snapshot = names;
			if (!snapshot.isOf(sources)) {
				snapshot = new NamesSnapshot(sources, collectNames(sources));
				names = snapshot;
			}
			return snapshot.names().clone();
		}

		@Override
		public Object getProperty(String name) {
			for (PropertySource<?> source : getSource().get()) {
				Object value = source.getProperty(PREFIX + name);
				if (value != null) {
					return value;
				}
			}
			return null;
		}

		private static String[] collectNames(List<PropertySource<?>> sources) {
			Set<String> plainNames = new LinkedHashSet<>();
			for (PropertySource<?> source : sources) {
				if (source instanceof EnumerablePropertySource<?> enumerable) {
					for (String name : enumerable.getPropertyNames()) {
						if (name.startsWith(PREFIX)) {
							plainNames.add(name.substring(PREFIX.length()));
						}
					}
				}
			}
			return plainNames.toArray(String[]::new);
		}

		private record NamesSnapshot(List<PropertySource<?>> sources, String[] names) {

			boolean isOf(List<PropertySource<?>> current) {
				if (current.size() != sources.size()) {
					return false;
				}
				for (int i = 0; i < current.size(); i++) {
					if (current.get(i) != sources.get(i)) {
						return false;
					}
				}
				return true;
			}
		}
	}
}
