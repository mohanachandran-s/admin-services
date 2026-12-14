/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import io.mosip.pms.exception.PartnerServiceResponseExceptionHandler;

/**
 * PMS in admin-service: the
 * {@link PartnerServiceResponseExceptionHandler} handlers for PMS controllers only, so admin and masterdata
 * errors keep their own advices. The global {@link PartnerServiceResponseExceptionHandler} itself is left out
 * of the merged import ({@code PmsModuleScanFilter.EMBEDDED_EXCLUDES}).
 * <p>
 * Imported by {@link PmsModuleImportConfig} (DESIGN section 3.2). As an advice it is also a component of admin's own
 * scan of {@code io.mosip.mergedadmin}, so it carries the same switch as that import: without PMS
 * ({@value PmsModuleImportConfig#ENABLED_PROPERTY}{@code =false}) admin-service has no PMS advice.
 * </p>
 */
@RestControllerAdvice(basePackages = PmsEmbeddedExceptionAdvice.PMS_BASE_PACKAGE)
@ConditionalOnProperty(name = PmsModuleImportConfig.ENABLED_PROPERTY, havingValue = "true", matchIfMissing = true)
public class PmsEmbeddedExceptionAdvice extends PartnerServiceResponseExceptionHandler {

	/** Package of the PMS controllers this advice applies to. */
	public static final String PMS_BASE_PACKAGE = "io.mosip.pms";

	/**
	 * The standalone PMS answer to a request no controller maps: there the unscoped advice handles
	 * {@link NoResourceFoundException} through {@code handleException}, giving Spring's 404 problem detail.
	 * Embedded, such a request has no PMS controller, so this scoped advice does not apply; the host's
	 * unmapped-path handler calls this method for the PMS prefixes instead. Not an exception handler.
	 *
	 * @param exception the unmapped request's exception
	 * @param request   the current request
	 * @return the 404 problem-detail response standalone PMS returns
	 */
	public final ResponseEntity<Object> handleUnmappedRequest(NoResourceFoundException exception,
			WebRequest request) {
		return handleNoResourceFoundException(exception, exception.getHeaders(), exception.getStatusCode(), request);
	}

	/**
	 * The standalone PMS answer to a method no PMS endpoint maps: there the unscoped advice handles
	 * {@link HttpRequestMethodNotSupportedException} through {@code handleException}, giving Spring's 405 problem
	 * detail with the {@code Allow} header. Embedded, the exception is raised before a controller is known, so
	 * {@link PmsMethodNotAllowedAdvice} calls this method for the PMS prefixes. Not an exception handler.
	 *
	 * @param exception the unsupported method
	 * @param request   the current request
	 * @return the 405 problem-detail response standalone PMS returns
	 */
	public final ResponseEntity<Object> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception,
			WebRequest request) {
		return handleHttpRequestMethodNotSupported(exception, exception.getHeaders(), exception.getStatusCode(),
				request);
	}

	/**
	 * The standalone PMS answer to a content type no PMS endpoint consumes: there the unscoped advice handles
	 * {@link HttpMediaTypeNotSupportedException} through {@code handleException}, giving Spring's 415 problem
	 * detail with the {@code Accept} header. Embedded, a {@code consumes} mismatch is raised before a controller is
	 * known, so {@link PmsMethodNotAllowedAdvice} calls this method for the PMS prefixes. Not an exception handler.
	 *
	 * @param exception the unsupported content type
	 * @param request   the current request
	 * @return the 415 problem-detail response standalone PMS returns
	 */
	public final ResponseEntity<Object> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException exception,
			WebRequest request) {
		return handleHttpMediaTypeNotSupported(exception, exception.getHeaders(), exception.getStatusCode(),
				request);
	}
}
