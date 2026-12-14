/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.config.DependencyDescriptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ContextAnnotationAutowireCandidateResolver;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.util.PlaceholderResolutionException;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Makes PMS code in admin-service read its configuration and JSON mapper as standalone PMS does (b20_fix_round A
 * and B, DESIGN ADR-PMS-2 and section 3.2). For an injection point declared by PMS code (see
 * {@link #isPmsCode(Class)}):
 * <ul>
 * <li>{@code @Value("${...}")}: the placeholders resolve against {@link PmsCodeEnvironment} ({@code pms.<key>}
 * first, nested placeholders included, then {@code <key>}). When they cannot be resolved there
 * and no setting with the prefix {@code pms.} is involved, the expression is left to the application's own
 * resolver; otherwise the injection fails, as in standalone PMS, and never gives admin's value;</li>
 * <li>an {@link Environment}: the {@link PmsCodeEnvironment}, so {@code environment.getProperty(...)} in PMS
 * services reads PMS's values;</li>
 * <li>an unqualified {@link ObjectMapper}: {@code pmsObjectMapper} ({@link PmsJacksonConfig}), the mapper standalone
 * PMS had (Boot's auto-configured one), not admin's {@code @Primary} mapper;</li>
 * <li>a PMS {@code @ConfigurationProperties} bean: bound again against {@link PmsCodeEnvironment} after Boot bound
 * it against the application environment.</li>
 * </ul>
 * Admin and masterdata injection points, and the merged-only PMS wiring (which reads admin's or PMS's values on
 * purpose), are unchanged.
 * <p>
 * Imported only by {@link PmsModuleImportConfig}; deliberately not a scanned {@code @Configuration}.
 * </p>
 */
public class PmsInjectionConfig {

	/** Package of PMS code. */
	static final String PMS_PACKAGE = "io.mosip.pms.";

	/** Merged-only PMS classes besides {@link PmsModuleScanFilter#MERGED_WIRING}: they choose their sources. */
	static final Set<String> MERGED_ONLY = Set.of(PmsConfigEnvironmentPostProcessor.class.getName(),
			PmsModuleConfiguration.class.getName(), PmsModuleScanFilter.class.getName(),
			PmsPropertyResolver.class.getName(), PmsSelfTokenInterceptor.class.getName(),
			PmsInjectionConfig.class.getName(), PmsCodeEnvironment.class.getName());

	private static final Logger LOGGER = LoggerFactory.getLogger(PmsInjectionConfig.class);

	/**
	 * @param type the class declaring an injection point
	 * @return {@code true} for PMS code that standalone PMS also had
	 */
	public static boolean isPmsCode(Class<?> type) {
		if (type == null) {
			return false;
		}
		String name = type.getName();
		int nested = name.indexOf('$');
		String topLevel = nested < 0 ? name : name.substring(0, nested);
		return topLevel.startsWith(PMS_PACKAGE) && !MERGED_ONLY.contains(topLevel)
				&& !PmsModuleScanFilter.isMergedWiring(topLevel);
	}

	/**
	 * @return the post-processor that installs {@link PmsAutowireCandidateResolver}
	 */
	@Bean
	public static PmsInjectionPostProcessor pmsInjectionPostProcessor() {
		return new PmsInjectionPostProcessor();
	}

	/**
	 * @return the post-processor that binds PMS {@code @ConfigurationProperties} beans PMS-first
	 */
	@Bean
	public static PmsConfigurationPropertiesRebinder pmsConfigurationPropertiesRebinder() {
		return new PmsConfigurationPropertiesRebinder();
	}

	/**
	 * Installs {@link PmsAutowireCandidateResolver} before any application bean is created.
	 */
	public static class PmsInjectionPostProcessor implements BeanFactoryPostProcessor, EnvironmentAware, PriorityOrdered {

		private ConfigurableEnvironment environment;

		@Override
		public void setEnvironment(Environment environment) {
			this.environment = environment instanceof ConfigurableEnvironment configurable ? configurable : null;
		}

		@Override
		public int getOrder() {
			return Ordered.HIGHEST_PRECEDENCE;
		}

		@Override
		public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
			if (!(beanFactory instanceof DefaultListableBeanFactory factory)) {
				LOGGER.warn("PMS injection is unchanged: the bean factory is a {}", beanFactory.getClass().getName());
				return;
			}
			PmsCodeEnvironment pmsCode = environment == null ? null : PmsCodeEnvironment.of(environment);
			if (pmsCode == null) {
				LOGGER.warn("No {} setting is present: PMS @Value and Environment read the application environment",
						PmsCodeEnvironment.PREFIX);
			}
			factory.setAutowireCandidateResolver(new PmsAutowireCandidateResolver(pmsCode));
		}
	}

	/**
	 * The context's candidate resolver, with the PMS-code rules of {@link PmsInjectionConfig}.
	 */
	public static class PmsAutowireCandidateResolver extends ContextAnnotationAutowireCandidateResolver {

		private final PmsCodeEnvironment pmsCode;

		/**
		 * @param pmsCode the PMS code Environment, or {@code null} when no {@code pms.} setting is present
		 */
		public PmsAutowireCandidateResolver(PmsCodeEnvironment pmsCode) {
			this.pmsCode = pmsCode;
		}

		@Override
		public Object getSuggestedValue(DependencyDescriptor descriptor) {
			Object value = super.getSuggestedValue(descriptor);
			if (!isPmsCode(descriptor.getMember().getDeclaringClass())) {
				return value;
			}
			if (value instanceof String expression) {
				return resolve(expression);
			}
			if (value != null) {
				return value;
			}
			Class<?> type = descriptor.getDependencyType();
			if (Environment.class.equals(type) && pmsCode != null) {
				return pmsCode;
			}
			if (ObjectMapper.class.equals(type) && !hasQualifier(descriptor) && getBeanFactory() != null
					&& getBeanFactory().containsBean(PmsJacksonConfig.PMS_OBJECT_MAPPER)) {
				return getBeanFactory().getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER, ObjectMapper.class);
			}
			return null;
		}

		/**
		 * @param expression a {@code @Value} expression
		 * @return the expression with its placeholders resolved PMS-first, or the expression itself when they
		 *         cannot be resolved that way (the application's resolver then decides)
		 * @throws IllegalArgumentException when they cannot be resolved that way and the application's resolver could
		 *                                  give admin's value of a setting that PMS has its own entry for
		 */
		String resolve(String expression) {
			if (pmsCode == null || !expression.contains("${")) {
				return expression;
			}
			String resolved;
			try {
				resolved = pmsCode.resolveRequiredPlaceholders(expression);
			} catch (PlaceholderResolutionException unresolvable) {
				if (pmsCode.readsPrefixedSetting(expression)) {
					// without the cause: its message also quotes the configured text around the placeholder
					throw new IllegalArgumentException("Could not resolve placeholder '" + unresolvable.getPlaceholder()
							+ "' for the partner-management setting in " + expression);
				}
				return expression;
			}
			if (!resolved.contains("${")) {
				return resolved;
			}
			// a value with a literal "${" would be resolved a second time by the application's resolver
			if (pmsCode.readsPrefixedSetting(expression)
					&& !expression.equals(pmsCode.getHost().resolvePlaceholders(expression))) {
				throw new IllegalArgumentException("The partner-management setting in " + expression
						+ " contains a literal \"${\", which is not supported");
			}
			return expression;
		}
	}

	/**
	 * Binds a PMS {@code @ConfigurationProperties} bean again against {@link PmsCodeEnvironment}, after Boot's
	 * binding against the application environment (it runs after Boot's binding post-processor).
	 */
	public static class PmsConfigurationPropertiesRebinder implements BeanPostProcessor, EnvironmentAware, Ordered {

		private Binder binder;

		@Override
		public void setEnvironment(Environment environment) {
			PmsCodeEnvironment pmsCode = environment instanceof ConfigurableEnvironment configurable
					? PmsCodeEnvironment.of(configurable)
					: null;
			this.binder = pmsCode == null ? null : Binder.get(pmsCode);
		}

		@Override
		public int getOrder() {
			return Ordered.LOWEST_PRECEDENCE;
		}

		@Override
		@SuppressWarnings({ "unchecked", "rawtypes" })
		public Object postProcessBeforeInitialization(Object bean, String beanName) {
			Class<?> type = ClassUtils.getUserClass(bean);
			if (binder == null || !isPmsCode(type)) {
				return bean;
			}
			ConfigurationProperties annotation = AnnotatedElementUtils.findMergedAnnotation(type,
					ConfigurationProperties.class);
			if (annotation != null) {
				String prefix = annotation.prefix().isEmpty() ? annotation.value() : annotation.prefix();
				binder.bind(prefix, Bindable.of((Class) type).withExistingValue(bean));
			}
			return bean;
		}
	}
}
