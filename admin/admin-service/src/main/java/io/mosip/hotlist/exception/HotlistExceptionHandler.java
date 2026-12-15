package io.mosip.hotlist.exception;

import io.mosip.hotlist.dto.HotlistRequestResponseDTO;
import io.mosip.hotlist.logger.HotlistLogger;
import io.mosip.hotlist.security.HotlistSecurityManager;
import io.mosip.kernel.core.exception.ServiceError;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.kernel.core.logger.spi.Logger;
import jakarta.annotation.Nullable;
import jakarta.servlet.ServletException;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.BeansException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.Objects;
import java.util.stream.Collectors;

import static io.mosip.hotlist.constant.HotlistErrorConstants.*;
import static io.mosip.hotlist.constant.HotlistErrorConstants.INVALID_REQUEST;

/**
 * The Class HotlistExceptionHandler.
 * <p>
 * Embedded in admin-service (DESIGN section 4b): scoped to the hotlist controllers ({@value #HOTLIST_PACKAGE}), so
 * its {@code Exception} catch-all and its {@link ResponseEntityExceptionHandler} methods never answer admin,
 * masterdata or PMS requests. Requests under {@code /v1/hotlist} without a handler get the standalone answer through
 * {@link #handleUnmappedRequest} (unmapped path) and {@link HotlistNoHandlerExceptionResolver} (wrong method,
 * unsupported content type); other paths keep their own module's answer. {@code HIGHEST_PRECEDENCE} puts it ahead of the unscoped advices of the application that are not
 * {@code HIGHEST_PRECEDENCE} themselves; among advices of equal order the registration order decides.
 *
 * @author Manoj SP
 */
@RestControllerAdvice(basePackages = HotlistExceptionHandler.HOTLIST_PACKAGE)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class HotlistExceptionHandler extends ResponseEntityExceptionHandler {

	/** The package of the controllers this advice answers for. */
	public static final String HOTLIST_PACKAGE = "io.mosip.hotlist";

	/** The Constant REQUEST_TIME. */
	private static final String REQUEST_TIME = "requesttime";

	/** The Constant EXPIRY_TIMESTAMP. */
	private static final CharSequence EXPIRY_TIMESTAMP = "expiryTimestamp";

	/** The Constant EXPIRY_TIMESTAMP_PATH. */
	private static final String EXPIRY_TIMESTAMP_PATH = "request/" + EXPIRY_TIMESTAMP;

	/** The Constant HOTLIST_SERVICE. */
	private static final String HOTLIST_SERVICE = "Hotlist-service";

	/** The Constant HOTLIST_EXCEPTION_HANDLER. */
	private static final String HOTLIST_EXCEPTION_HANDLER = "HotlistExceptionHandler";

	/** The mosip logger. */
	private static Logger mosipLogger = HotlistLogger.getLogger(HotlistExceptionHandler.class);

	/**
	 * Handle all exceptions.
	 *
	 * @param ex      the ex
	 * @param request the request
	 * @return the response entity
	 */
	@ExceptionHandler(Exception.class)
	protected ResponseEntity<Object> handleAllExceptions(Exception ex) {
		mosipLogger.error(HotlistSecurityManager.getUser(), HOTLIST_SERVICE, HOTLIST_EXCEPTION_HANDLER,
				"handleAllExceptions - \n" + ExceptionUtils.getStackTrace(ex));
		return new ResponseEntity<>(
				buildExceptionResponse(UNKNOWN_ERROR.getErrorCode(), UNKNOWN_ERROR.getErrorMessage()), HttpStatus.OK);
	}

	/**
	 * Handle access denied exception.
	 *
	 * @param ex      the ex
	 * @param request the request
	 * @return the response entity
	 */
	@ExceptionHandler(AccessDeniedException.class)
	protected ResponseEntity<ResponseWrapper<HotlistRequestResponseDTO>> handleAccessDeniedException(Exception ex) {
		mosipLogger.error(HotlistSecurityManager.getUser(), HOTLIST_SERVICE, HOTLIST_EXCEPTION_HANDLER,
				"handleAccessDeniedException - \n" + ExceptionUtils.getStackTrace(ex));
		return new ResponseEntity<>(
				buildExceptionResponse(AUTHORIZATION_FAILED.getErrorCode(), AUTHORIZATION_FAILED.getErrorMessage()),
				HttpStatus.OK);
	}

	/**
	 * Handle id app exception.
	 *
	 * @param ex      the ex
	 * @param request the request
	 * @return the response entity
	 */
	@ExceptionHandler(HotlistAppException.class)
	protected ResponseEntity<ResponseWrapper<HotlistRequestResponseDTO>> handleHotlistAppException(
			HotlistAppException ex) {
		mosipLogger.error(HotlistSecurityManager.getUser(), HOTLIST_SERVICE, HOTLIST_EXCEPTION_HANDLER,
				"handleIdAppException - \n" + ExceptionUtils.getStackTrace(ex));
		return new ResponseEntity<>(
				buildExceptionResponse(UNKNOWN_ERROR.getErrorCode(), UNKNOWN_ERROR.getErrorMessage()), HttpStatus.OK);
	}

	/**
	 * Handle exception internal.
	 *
	 * @param ex           the ex
	 * @param errorMessage the error message
	 * @param headers      the headers
	 * @param status       the status
	 * @param request      the request
	 * @return the response entity
	 */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object errorMessage,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		mosipLogger.error(HotlistSecurityManager.getUser(), HOTLIST_SERVICE, HOTLIST_EXCEPTION_HANDLER,
				"handleExceptionInternal - \n" + (ex instanceof MethodArgumentNotValidException
						? ((MethodArgumentNotValidException) ex).getBindingResult().getAllErrors()
						: ExceptionUtils.getStackTrace(ex)));
		if (ex instanceof MethodArgumentNotValidException) {
			ResponseWrapper<HotlistRequestResponseDTO> response = new ResponseWrapper<>();
			response.setErrors(((MethodArgumentNotValidException) ex).getBindingResult().getAllErrors().stream()
					.map(objectError -> new ServiceError(objectError.getCode(), objectError.getDefaultMessage()))
					.collect(Collectors.toList()));
			return new ResponseEntity<>(response, HttpStatus.OK);
		} else if (ex instanceof HttpMessageNotReadableException && Objects.nonNull(ex.getCause())
				&& org.apache.commons.lang3.exception.ExceptionUtils.getRootCause(ex).getClass()
						.isAssignableFrom(DateTimeParseException.class)) {
			String expMsg=((HttpMessageNotReadableException) ex).getMessage() ;
			if (null!=expMsg && expMsg.contains(EXPIRY_TIMESTAMP)) {
				return new ResponseEntity<>(
						buildExceptionResponse(INVALID_INPUT_PARAMETER.getErrorCode(),
								String.format(INVALID_INPUT_PARAMETER.getErrorMessage(), EXPIRY_TIMESTAMP_PATH)),
						HttpStatus.OK);
			} else if (null!=expMsg && expMsg.contains(REQUEST_TIME)) {
				return new ResponseEntity<>(buildExceptionResponse(INVALID_INPUT_PARAMETER.getErrorCode(),
						String.format(INVALID_INPUT_PARAMETER.getErrorMessage(), REQUEST_TIME)), HttpStatus.OK);
			} else {
				return new ResponseEntity<>(
						buildExceptionResponse(INVALID_REQUEST.getErrorCode(), INVALID_REQUEST.getErrorMessage()),
						HttpStatus.OK);
			}
		} else if (ex instanceof HttpMessageNotReadableException || ex instanceof ServletException
				|| ex instanceof BeansException) {
			return new ResponseEntity<>(
					buildExceptionResponse(INVALID_REQUEST.getErrorCode(), INVALID_REQUEST.getErrorMessage()),
					HttpStatus.OK);
		} else {
			return handleAllExceptions(ex);
		}
	}

	/**
	 * The standalone hotlist answer to a request no hotlist endpoint maps: there this advice handled Spring's
	 * {@link NoResourceFoundException} through {@code handleException}, which ends in
	 * {@link #handleExceptionInternal}. Embedded, admin's {@code UnmappedPathExceptionHandler} calls this method for
	 * {@code /v1/hotlist} through the hotlist {@code ServiceModule}. Not an exception handler.
	 *
	 * @param exception the unmapped request
	 * @param request   the current request
	 * @return the response standalone hotlist returns, with HTTP 200
	 */
	public final ResponseEntity<Object> handleUnmappedRequest(NoResourceFoundException exception,
			WebRequest request) {
		return handleNoResourceFoundException(exception, exception.getHeaders(), exception.getStatusCode(), request);
	}

	/**
	 * The standalone hotlist answer to a request with a method no hotlist endpoint maps: there this advice handled
	 * Spring's {@link HttpRequestMethodNotSupportedException} through {@code handleException}, which ends in
	 * {@link #handleExceptionInternal} ({@code ADM-HTL-004}, HTTP 200). Embedded, Spring raises it before a hotlist
	 * controller is known, so {@link HotlistNoHandlerExceptionResolver} calls this method for {@code /v1/hotlist}.
	 * Not an exception handler.
	 *
	 * @param exception the unsupported method
	 * @param request   the current request
	 * @return the response standalone hotlist returns
	 */
	public final ResponseEntity<Object> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception,
			WebRequest request) {
		return handleHttpRequestMethodNotSupported(exception, exception.getHeaders(), exception.getStatusCode(),
				request);
	}

	/**
	 * The standalone hotlist answer to a content type a hotlist {@code consumes} mapping does not accept, as
	 * {@link #handleMethodNotSupported}: {@code ADM-HTL-004}, HTTP 200. Not an exception handler.
	 *
	 * @param exception the unsupported content type
	 * @param request   the current request
	 * @return the response standalone hotlist returns
	 */
	public final ResponseEntity<Object> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException exception,
			WebRequest request) {
		return handleHttpMediaTypeNotSupported(exception, exception.getHeaders(), exception.getStatusCode(), request);
	}

	/**
	 * Builds the exception response.
	 *
	 * @param errorCode    the error code
	 * @param errorMessage the error message
	 * @return the object
	 */
	private ResponseWrapper<HotlistRequestResponseDTO> buildExceptionResponse(String errorCode, String errorMessage) {
		ResponseWrapper<HotlistRequestResponseDTO> response = new ResponseWrapper<>();
		response.setErrors(Collections.singletonList(new ServiceError(errorCode, errorMessage)));
		return response;
	}
}
