/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertyResolver;
import org.springframework.stereotype.Component;

/**
 * Property lookups for PMS settings that admin-service also defines with other
 * values (DESIGN ADR-PMS-2, both_property_sets): the PMS datasource keys
 * ({@code javax.persistence.jdbc.*}, {@code hikari.*}, {@code hibernate.*}).
 * <p>
 * It reads {@link PmsCodeEnvironment}: {@code pms.<key>} first, then {@code <key>}.
 * When the configuration has no {@code pms.} setting, it reads the application
 * Environment and logs a warning.
 * <p>
 * Deliberately not a {@link PropertyResolver} itself, so it never competes with
 * the Environment for by-type injection.
 * </p>
 */
@Component(PmsPropertyResolver.BEAN_NAME)
public class PmsPropertyResolver {

	/** Bean name of the PMS property resolver. */
	public static final String BEAN_NAME = "pmsPropertyResolver";

	private static final Logger LOGGER = LoggerFactory.getLogger(PmsPropertyResolver.class);

	private final PropertyResolver delegate;

	/**
	 * @param environment the application Environment
	 */
	public PmsPropertyResolver(Environment environment) {
		this.delegate = select(environment);
	}

	/**
	 * @param environment the application Environment
	 * @return the PMS view of it ({@code environment} itself when it is one already), or {@code environment} when it
	 *         has no {@code pms.} setting
	 */
	public static PropertyResolver select(Environment environment) {
		if (environment instanceof PmsCodeEnvironment) {
			return environment;
		}
		PmsCodeEnvironment pmsView = environment instanceof ConfigurableEnvironment configurable
				? PmsCodeEnvironment.of(configurable)
				: null;
		if (pmsView != null) {
			return pmsView;
		}
		LOGGER.warn("No {} setting is present: PMS datasource keys are read from the application environment",
				PmsCodeEnvironment.PREFIX);
		return environment;
	}

	/**
	 * @return the resolver lookups go to
	 */
	public PropertyResolver getPropertyResolver() {
		return delegate;
	}

	/**
	 * @param key property name
	 * @return {@code true} when the key is defined
	 */
	public boolean containsProperty(String key) {
		return delegate.containsProperty(key);
	}

	/**
	 * @param key property name
	 * @return the resolved value, or {@code null}
	 */
	public String getProperty(String key) {
		return delegate.getProperty(key);
	}

	/**
	 * Same contract as {@code @Value("${key}")}: fails when the key is not defined.
	 *
	 * @param key property name
	 * @return the resolved value
	 * @throws IllegalStateException when the key is not defined
	 */
	public String getRequiredProperty(String key) {
		return delegate.getRequiredProperty(key);
	}

	/**
	 * @param key          property name
	 * @param targetType   value type
	 * @param defaultValue value when the key is not defined
	 * @param <T>          value type
	 * @return the converted value, or {@code defaultValue}
	 */
	public <T> T getProperty(String key, Class<T> targetType, T defaultValue) {
		return delegate.getProperty(key, targetType, defaultValue);
	}
}
