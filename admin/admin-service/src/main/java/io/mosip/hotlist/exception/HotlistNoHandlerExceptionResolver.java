package io.mosip.hotlist.exception;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.UrlPathHelper;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The standalone hotlist answer to a request Spring rejects while it looks up the handler (implementation review 1,
 * IR1-2): a method no hotlist endpoint maps ({@link HttpRequestMethodNotSupportedException}) or a content type a
 * hotlist {@code consumes} mapping does not accept ({@link HttpMediaTypeNotSupportedException}). Standalone, the
 * unscoped {@link HotlistExceptionHandler} answered both with {@code ADM-HTL-004} and HTTP 200; embedded it is scoped
 * to the hotlist controllers and no controller is known yet.
 * <p>
 * Modelled on PMS's {@code PmsMethodNotAllowedAdvice}, but a resolver rather than an unscoped advice: two unscoped
 * advices for the same exception cannot both answer (Spring uses the first and does not try the next one when it
 * rethrows), so a hotlist advice would take PMS's 405 and 415 away, or the reverse. This resolver runs before Spring
 * MVC's resolvers (order {@value #ORDER}; theirs is 0) and only acts when no handler is known and the path is under
 * the hotlist prefix; for anything else it returns {@code null}, and the request gets the answer it had before
 * (admin, masterdata, PMS, or Spring's default).
 * </p>
 * <p>
 * The body is written with the hotlist mapper, as the hotlist converter writes hotlist answers. Registered by
 * {@code HotlistJacksonConfig} (imported only by {@code HotlistModuleImportConfig}), so it follows the hotlist switch.
 * </p>
 */
public class HotlistNoHandlerExceptionResolver implements HandlerExceptionResolver, Ordered {

	/** Before Spring MVC's {@code HandlerExceptionResolverComposite} (order 0). */
	public static final int ORDER = -1;

	private final ObjectProvider<HotlistExceptionHandler> exceptionHandler;

	private final ObjectMapper objectMapper;

	private final String pathPrefix;

	/**
	 * @param exceptionHandler the hotlist advice that builds the answer
	 * @param objectMapper     the hotlist mapper
	 * @param pathPrefix       the hotlist URL prefix
	 */
	public HotlistNoHandlerExceptionResolver(ObjectProvider<HotlistExceptionHandler> exceptionHandler,
			ObjectMapper objectMapper, String pathPrefix) {
		this.exceptionHandler = exceptionHandler;
		this.objectMapper = objectMapper;
		this.pathPrefix = pathPrefix;
	}

	@Override
	public int getOrder() {
		return ORDER;
	}

	/**
	 * @return {@code null} (not resolved) unless no handler is known, the path is under the hotlist prefix and the
	 *         exception is an unsupported method or content type; otherwise an empty view after the hotlist answer was
	 *         written
	 */
	@Override
	public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, Object handler,
			Exception exception) {
		if (handler != null || response.isCommitted() || !isHotlistPath(request)) {
			return null;
		}
		HotlistExceptionHandler advice = exceptionHandler.getIfAvailable();
		if (advice == null) {
			return null;
		}
		ServletWebRequest webRequest = new ServletWebRequest(request, response);
		ResponseEntity<Object> answer;
		if (exception instanceof HttpRequestMethodNotSupportedException methodNotSupported) {
			answer = advice.handleMethodNotSupported(methodNotSupported, webRequest);
		} else if (exception instanceof HttpMediaTypeNotSupportedException mediaTypeNotSupported) {
			answer = advice.handleMediaTypeNotSupported(mediaTypeNotSupported, webRequest);
		} else {
			return null;
		}
		if (answer == null) {
			return null;
		}
		write(answer, response);
		return new ModelAndView();
	}

	private boolean isHotlistPath(HttpServletRequest request) {
		return UrlPathHelper.defaultInstance.getPathWithinApplication(request).startsWith(pathPrefix + "/");
	}

	private void write(ResponseEntity<Object> answer, HttpServletResponse response) {
		response.setStatus(answer.getStatusCode().value());
		answer.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		try {
			objectMapper.writeValue(response.getOutputStream(), answer.getBody());
		} catch (IOException e) {
			throw new UncheckedIOException("hotlist answer to " + answer.getStatusCode() + " not written", e);
		}
	}
}
