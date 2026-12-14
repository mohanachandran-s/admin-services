/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.jackson2.autoconfigure.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.task.ThreadPoolTaskExecutorBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * PMS-only JSON and async beans of PMS in admin-service.
 * <p>
 * Admin-service owns the application's {@code @Primary} ObjectMapper, so Boot's
 * auto-configured Jackson 2 mapper (the one standalone PMS serves its HTTP
 * bodies with) backs off there. These beans give the PMS controllers that same
 * mapper again without touching admin:
 * </p>
 * <ul>
 * <li>{@code pmsObjectMapper}: built exactly as Boot's
 * {@code Jackson2AutoConfiguration} builds {@code jackson2ObjectMapper}
 * (a {@link Jackson2ObjectMapperBuilder} with the application context and every
 * {@link Jackson2ObjectMapperBuilderCustomizer}, then
 * {@code createXmlMapper(false).build()}).</li>
 * <li>{@code pmsJsonMessageConverter}: a Jackson 2 converter on that mapper that
 * only accepts requests under the PMS path prefixes, inserted just ahead of the
 * application's first JSON object converter (so String, byte[] and resource
 * converters keep their standalone precedence).</li>
 * <li>{@code pmsAsyncExecutor}: a guard for PMS {@code @EnableAsync}; PMS has no
 * {@code @Async} method today.</li>
 * </ul>
 * <p>
 * Each bean is {@code defaultCandidate = false}: it is never injected by type and
 * is ignored by {@code @ConditionalOnMissingBean}, so admin's ObjectMapper and
 * Boot's {@code applicationTaskExecutor} are unchanged.
 * <p>
 * Imported only by {@link PmsModuleImportConfig} (DESIGN section 3.2); deliberately not a scanned
 * {@code @Configuration}, so the PMS-only test context does not pick it up.
 * </p>
 */
@SuppressWarnings("removal")
public class PmsJacksonConfig {

	/** Bean name of the PMS Jackson 2 mapper. */
	public static final String PMS_OBJECT_MAPPER = "pmsObjectMapper";

	/** Bean name of the PMS-scoped JSON converter. */
	public static final String PMS_JSON_MESSAGE_CONVERTER = "pmsJsonMessageConverter";

	/** Bean name of the PMS async executor. */
	public static final String PMS_ASYNC_EXECUTOR = "pmsAsyncExecutor";

	/** Thread name prefix of {@link #PMS_ASYNC_EXECUTOR}. */
	public static final String PMS_ASYNC_THREAD_PREFIX = "pms-task-";

	/**
	 * The mapper standalone PMS uses for its HTTP bodies (Boot's
	 * {@code jackson2ObjectMapper}), rebuilt under a PMS name.
	 *
	 * @param applicationContext the context (handler instantiator, as Boot)
	 * @param customizers        the Jackson 2 builder customizers, in order
	 * @return the PMS mapper
	 */
	@Bean(name = PMS_OBJECT_MAPPER, defaultCandidate = false)
	public ObjectMapper pmsObjectMapper(ApplicationContext applicationContext,
			ObjectProvider<Jackson2ObjectMapperBuilderCustomizer> customizers) {
		Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
		builder.applicationContext(applicationContext);
		customizers.orderedStream().forEach(customizer -> customizer.customize(builder));
		return builder.createXmlMapper(false).build();
	}

	/**
	 * The JSON converter of the PMS controllers.
	 *
	 * @param objectMapper        {@code pmsObjectMapper}
	 * @param pmsPropertyResolver the PMS property lookups: the PMS path prefixes are PMS keys
	 *                            ({@code mosip.pms.partner.path-prefix}, {@code mosip.pms.policy.path-prefix})
	 * @return the converter
	 */
	@Bean(name = PMS_JSON_MESSAGE_CONVERTER, defaultCandidate = false)
	public PmsJsonMessageConverter pmsJsonMessageConverter(@Qualifier(PMS_OBJECT_MAPPER) ObjectMapper objectMapper,
			PmsPropertyResolver pmsPropertyResolver) {
		String partnerPathPrefix = pmsPropertyResolver.getProperty(PmsSecurityEnvironmentPostProcessor.PARTNER_PATH_PREFIX,
				String.class, PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX);
		String policyPathPrefix = pmsPropertyResolver.getProperty(PmsSecurityEnvironmentPostProcessor.POLICY_PATH_PREFIX,
				String.class, PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX);
		return new PmsJsonMessageConverter(objectMapper, List.of(partnerPathPrefix, policyPathPrefix));
	}

	/**
	 * Adds {@code pmsJsonMessageConverter} to the MVC converters.
	 *
	 * @param converter {@code pmsJsonMessageConverter}
	 * @return the MVC configurer
	 */
	@Bean
	public WebMvcConfigurer pmsJsonMessageConverterConfigurer(
			@Qualifier(PMS_JSON_MESSAGE_CONVERTER) PmsJsonMessageConverter converter) {
		return new WebMvcConfigurer() {
			@Override
			public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
				PmsJsonMessageConverter.register(converters, converter);
			}
		};
	}

	/**
	 * Executor for PMS {@code @Async("pmsAsyncExecutor")} methods.
	 *
	 * @param builders Boot's executor builder, when present
	 * @return the executor
	 */
	@Bean(name = PMS_ASYNC_EXECUTOR, defaultCandidate = false)
	public ThreadPoolTaskExecutor pmsAsyncExecutor(ObjectProvider<ThreadPoolTaskExecutorBuilder> builders) {
		return builders.getIfAvailable(ThreadPoolTaskExecutorBuilder::new).threadNamePrefix(PMS_ASYNC_THREAD_PREFIX)
				.build();
	}

	/**
	 * Jackson 2 JSON converter that reads and writes only for requests under the
	 * PMS path prefixes (error dispatches are judged by their original URI). For
	 * any other request it declines, and the next converter (admin's) is used.
	 */
	public static class PmsJsonMessageConverter extends MappingJackson2HttpMessageConverter {

		private final List<String> pathPrefixes;

		/**
		 * @param objectMapper the mapper to read and write with
		 * @param pathPrefixes request path prefixes (after the context path) served by PMS
		 */
		public PmsJsonMessageConverter(ObjectMapper objectMapper, List<String> pathPrefixes) {
			super(objectMapper);
			this.pathPrefixes = pathPrefixes.stream().map(PmsJsonMessageConverter::trimTrailingSlash).toList();
		}

		/**
		 * Inserts {@code converter} just before the first converter of the list that
		 * writes a JSON object, or appends it when there is none.
		 *
		 * @param converters the MVC converters
		 * @param converter  the PMS converter
		 */
		public static void register(List<HttpMessageConverter<?>> converters, PmsJsonMessageConverter converter) {
			int index = converters.size();
			for (int i = 0; i < converters.size(); i++) {
				if (converters.get(i).canWrite(LinkedHashMap.class, MediaType.APPLICATION_JSON)) {
					index = i;
					break;
				}
			}
			converters.add(index, converter);
		}

		/**
		 * @return the path prefixes this converter serves
		 */
		public List<String> getPathPrefixes() {
			return pathPrefixes;
		}

		@Override
		public boolean canRead(Class<?> clazz, MediaType mediaType) {
			return isPmsRequest() && super.canRead(clazz, mediaType);
		}

		@Override
		public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
			return isPmsRequest() && super.canRead(type, contextClass, mediaType);
		}

		@Override
		public boolean canWrite(Class<?> clazz, MediaType mediaType) {
			return isPmsRequest() && super.canWrite(clazz, mediaType);
		}

		@Override
		public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) {
			return isPmsRequest() && super.canWrite(type, clazz, mediaType);
		}

		/**
		 * @return {@code true} when the current request path is under a PMS prefix
		 */
		protected boolean isPmsRequest() {
			RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
			if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
				return false;
			}
			HttpServletRequest request = servletAttributes.getRequest();
			Object errorUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
			String uri = errorUri instanceof String value ? value : request.getRequestURI();
			if (uri == null) {
				return false;
			}
			String contextPath = request.getContextPath();
			String path = contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)
					? uri.substring(contextPath.length())
					: uri;
			return pathPrefixes.stream().anyMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"));
		}

		private static String trimTrailingSlash(String prefix) {
			return prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
		}
	}
}
