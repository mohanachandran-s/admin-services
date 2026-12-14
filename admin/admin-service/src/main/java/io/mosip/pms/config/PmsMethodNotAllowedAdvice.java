/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.util.UrlPathHelper;

/**
 * The standalone PMS answer to a request with a method no PMS endpoint maps (DESIGN section 9, R-405): 405 with
 * Spring's problem detail ({@code $.status}); and, by the same route, to a content type a PMS {@code consumes}
 * mapping does not accept (decision r415_pms_scoped_handler): 415 with Spring's problem detail.
 * <p>
 * Spring raises {@link HttpRequestMethodNotSupportedException} while it looks up the handler, so no controller is
 * known and the package-scoped {@link PmsEmbeddedExceptionAdvice} does not apply; standalone PMS answered through
 * its global advice. This advice is unscoped, like admin's {@code UnmappedPathExceptionHandler}, but answers only
 * under the PMS prefixes, through {@link PmsEmbeddedExceptionAdvice}. Any other path is rethrown, which leaves
 * Spring's default 405 or 415 as before. A 415 raised inside a PMS controller gets the same problem detail from
 * either advice; one raised inside an admin or masterdata controller is handled by that package's advice, which
 * is ordered before this one ({@code @Order} on admin's and masterdata's exception advices).
 * </p>
 * <p>
 * Imported by {@link PmsModuleImportConfig}; as an advice it is also a component of admin's scan of
 * {@code io.mosip.mergedadmin}, so it carries the same switch as that import.
 * </p>
 */
@RestControllerAdvice
@ConditionalOnProperty(name = PmsModuleImportConfig.ENABLED_PROPERTY, havingValue = "true", matchIfMissing = true)
public class PmsMethodNotAllowedAdvice {

	private final ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice;

	private final List<String> pathPrefixes;

	/**
	 * @param exceptionAdvice     the PMS advice that writes the answer
	 * @param pmsPropertyResolver the PMS property lookups ({@code mosip.pms.partner.path-prefix},
	 *                            {@code mosip.pms.policy.path-prefix})
	 */
	public PmsMethodNotAllowedAdvice(ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice,
			PmsPropertyResolver pmsPropertyResolver) {
		this.exceptionAdvice = exceptionAdvice;
		this.pathPrefixes = List.of(
				pmsPropertyResolver.getProperty(PmsSecurityEnvironmentPostProcessor.PARTNER_PATH_PREFIX, String.class,
						PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX),
				pmsPropertyResolver.getProperty(PmsSecurityEnvironmentPostProcessor.POLICY_PATH_PREFIX, String.class,
						PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX));
	}

	/**
	 * @param request   the current request
	 * @param exception the unsupported method
	 * @return the 405 problem detail standalone PMS returns, for a path under a PMS prefix
	 * @throws HttpRequestMethodNotSupportedException the same exception for any other path, or when the PMS
	 *                                                 advice is absent
	 */
	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<Object> handleMethodNotSupported(HttpServletRequest request,
			HttpRequestMethodNotSupportedException exception) throws HttpRequestMethodNotSupportedException {
		PmsEmbeddedExceptionAdvice advice = pmsAdviceFor(request);
		if (advice != null) {
			return advice.handleMethodNotSupported(exception, new ServletWebRequest(request));
		}
		// rethrowing the same exception leaves it unresolved, so Spring answers with its 405
		throw exception;
	}

	/**
	 * @param request   the current request
	 * @param exception the unsupported content type
	 * @return the 415 problem detail standalone PMS returns, for a path under a PMS prefix
	 * @throws HttpMediaTypeNotSupportedException the same exception for any other path, or when the PMS advice is
	 *                                            absent
	 */
	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<Object> handleMediaTypeNotSupported(HttpServletRequest request,
			HttpMediaTypeNotSupportedException exception) throws HttpMediaTypeNotSupportedException {
		PmsEmbeddedExceptionAdvice advice = pmsAdviceFor(request);
		if (advice != null) {
			return advice.handleMediaTypeNotSupported(exception, new ServletWebRequest(request));
		}
		// rethrowing the same exception leaves it unresolved, so Spring answers with its 415
		throw exception;
	}

	private PmsEmbeddedExceptionAdvice pmsAdviceFor(HttpServletRequest request) {
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		if (pathPrefixes.stream().noneMatch(prefix -> path.startsWith(prefix + "/"))) {
			return null;
		}
		return exceptionAdvice.getIfAvailable();
	}
}
