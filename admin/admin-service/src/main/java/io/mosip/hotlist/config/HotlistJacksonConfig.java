package io.mosip.hotlist.config;

import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.jackson2.autoconfigure.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.hotlist.exception.HotlistExceptionHandler;
import io.mosip.hotlist.exception.HotlistNoHandlerExceptionResolver;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The JSON mapper of hotlist in admin-service (DESIGN section 5, OM-1, user decision "Own mapper").
 * <p>
 * Standalone hotlist served and read its bodies with Boot's auto-configured Jackson 2 mapper. Admin-service's
 * {@code @Primary} mapper ({@code LocalDateLocalTimeConfig}) writes and reads {@code LocalDateTime} only as
 * {@code yyyy-MM-dd'T'HH:mm:ss.SSS'Z'}, so {@code expiryTimestamp} would be written differently and block requests
 * without millis or without {@code Z} would be rejected ({@code HotlistObjectMapperProbeTest}). These beans give
 * hotlist the standalone mapper again, without touching the shared one:
 * </p>
 * <ul>
 * <li>{@value #HOTLIST_OBJECT_MAPPER}: built as Boot's {@code Jackson2AutoConfiguration} builds
 * {@code jackson2ObjectMapper}, as {@code pmsObjectMapper} is; injected by name into the hotlist code that maps
 * with Jackson ({@code HotlistServiceImpl}, {@code RestHelper}).</li>
 * <li>{@value #HOTLIST_JSON_MESSAGE_CONVERTER}: a Jackson 2 converter on that mapper that reads and writes only for
 * requests under {@link HotlistServiceModuleConfig#HOTLIST_PREFIX}, ahead of the application's first JSON object
 * converter.</li>
 * </ul>
 * <p>
 * Both are {@code defaultCandidate = false}: never injected by type, so admin's ObjectMapper stays the one every other
 * module gets. Imported only by {@link HotlistModuleImportConfig}; not a scanned {@code @Configuration}.
 * </p>
 */
@SuppressWarnings("removal")
public class HotlistJacksonConfig {

	/** Bean name of the hotlist Jackson 2 mapper. */
	public static final String HOTLIST_OBJECT_MAPPER = "hotlistObjectMapper";

	/** Bean name of the hotlist-scoped JSON converter. */
	public static final String HOTLIST_JSON_MESSAGE_CONVERTER = "hotlistJsonMessageConverter";

	/**
	 * The mapper standalone hotlist used (Boot's {@code jackson2ObjectMapper}), under a hotlist name.
	 *
	 * @param applicationContext the context (handler instantiator, as Boot)
	 * @param customizers        the Jackson 2 builder customizers, in order
	 * @return the hotlist mapper
	 */
	@Bean(name = HOTLIST_OBJECT_MAPPER, defaultCandidate = false)
	public ObjectMapper hotlistObjectMapper(ApplicationContext applicationContext,
			ObjectProvider<Jackson2ObjectMapperBuilderCustomizer> customizers) {
		Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
		builder.applicationContext(applicationContext);
		customizers.orderedStream().forEach(customizer -> customizer.customize(builder));
		return builder.createXmlMapper(false).build();
	}

	/**
	 * The JSON converter of the hotlist controllers.
	 *
	 * @param objectMapper {@value #HOTLIST_OBJECT_MAPPER}
	 * @return the converter
	 */
	@Bean(name = HOTLIST_JSON_MESSAGE_CONVERTER, defaultCandidate = false)
	public HotlistJsonMessageConverter hotlistJsonMessageConverter(
			@Qualifier(HOTLIST_OBJECT_MAPPER) ObjectMapper objectMapper) {
		return new HotlistJsonMessageConverter(objectMapper, HotlistServiceModuleConfig.HOTLIST_PREFIX);
	}

	/**
	 * Adds {@value #HOTLIST_JSON_MESSAGE_CONVERTER} to the MVC converters.
	 *
	 * @param converter {@value #HOTLIST_JSON_MESSAGE_CONVERTER}
	 * @return the MVC configurer
	 */
	@Bean
	public WebMvcConfigurer hotlistJsonMessageConverterConfigurer(
			@Qualifier(HOTLIST_JSON_MESSAGE_CONVERTER) HotlistJsonMessageConverter converter) {
		return new WebMvcConfigurer() {
			@Override
			public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
				HotlistJsonMessageConverter.register(converters, converter);
			}
		};
	}

	/**
	 * A wrong method or an unsupported content type under {@value HotlistServiceModuleConfig#HOTLIST_PREFIX} gets
	 * the answer standalone hotlist gave it ({@code ADM-HTL-004}, HTTP 200), raised before a hotlist controller is
	 * known (IR1-2). Declared here, next to the mapper it needs.
	 *
	 * @param exceptionHandler the hotlist exception handler
	 * @param objectMapper     the hotlist mapper ({@value #HOTLIST_OBJECT_MAPPER})
	 * @return the resolver, acting only under {@value HotlistServiceModuleConfig#HOTLIST_PREFIX}
	 */
	@Bean
	public HotlistNoHandlerExceptionResolver hotlistNoHandlerExceptionResolver(
			ObjectProvider<HotlistExceptionHandler> exceptionHandler,
			@Qualifier(HOTLIST_OBJECT_MAPPER) ObjectMapper objectMapper) {
		return new HotlistNoHandlerExceptionResolver(exceptionHandler, objectMapper,
				HotlistServiceModuleConfig.HOTLIST_PREFIX);
	}

	/**
	 * Jackson 2 JSON converter that reads and writes only for requests under the hotlist prefix (an error dispatch is
	 * judged by its original URI). For any other request it declines, and the next converter is used.
	 */
	public static class HotlistJsonMessageConverter extends MappingJackson2HttpMessageConverter {

		private final String pathPrefix;

		/**
		 * @param objectMapper the mapper to read and write with
		 * @param pathPrefix   the request path prefix (after the context path) served by hotlist
		 */
		public HotlistJsonMessageConverter(ObjectMapper objectMapper, String pathPrefix) {
			super(objectMapper);
			this.pathPrefix = pathPrefix.endsWith("/") ? pathPrefix.substring(0, pathPrefix.length() - 1) : pathPrefix;
		}

		/**
		 * Inserts {@code converter} just before the first converter that writes a JSON object, or appends it.
		 *
		 * @param converters the MVC converters
		 * @param converter  the hotlist converter
		 */
		public static void register(List<HttpMessageConverter<?>> converters, HotlistJsonMessageConverter converter) {
			int index = converters.size();
			for (int i = 0; i < converters.size(); i++) {
				if (converters.get(i).canWrite(LinkedHashMap.class, MediaType.APPLICATION_JSON)) {
					index = i;
					break;
				}
			}
			converters.add(index, converter);
		}

		/** @return the path prefix this converter serves */
		public String getPathPrefix() {
			return pathPrefix;
		}

		@Override
		public boolean canRead(Class<?> clazz, MediaType mediaType) {
			return isHotlistRequest() && super.canRead(clazz, mediaType);
		}

		@Override
		public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
			return isHotlistRequest() && super.canRead(type, contextClass, mediaType);
		}

		@Override
		public boolean canWrite(Class<?> clazz, MediaType mediaType) {
			return isHotlistRequest() && super.canWrite(clazz, mediaType);
		}

		@Override
		public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) {
			return isHotlistRequest() && super.canWrite(type, clazz, mediaType);
		}

		/** @return {@code true} when the current request path is under the hotlist prefix */
		protected boolean isHotlistRequest() {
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
			return path.equals(pathPrefix) || path.startsWith(pathPrefix + "/");
		}
	}
}
