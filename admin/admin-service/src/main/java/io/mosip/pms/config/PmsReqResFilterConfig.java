/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/**
 * PMS in admin-service: registers the partner {@link ReqResFilter}
 * on {@code mosip.pms.reqres-filter.url-patterns} (comma-separated, default {@code /*}) under the filter name
 * {@code pmsReqResFilter}, so it can be limited to the PMS URLs and its name stays distinct from admin's
 * request filters in the shared servlet context.
 * <p>
 * Imported only by {@link PmsModuleImportConfig} (DESIGN section 3.2); deliberately not a scanned
 * {@code @Configuration}, so the PMS-only test context does not pick it up.
 * </p>
 */
public class PmsReqResFilterConfig {

	/** Property listing the URL patterns of the partner ReqResFilter (comma-separated). */
	public static final String URL_PATTERNS_PROPERTY = "mosip.pms.reqres-filter.url-patterns";

	/** Filter name when PMS is embedded in admin-service. */
	public static final String EMBEDDED_FILTER_NAME = "pmsReqResFilter";

	@Value("${" + URL_PATTERNS_PROPERTY + ":/*}")
	private String[] urlPatterns;

	@Bean("pmsReqResFilterRegistration")
	public FilterRegistrationBean<ReqResFilter> pmsReqResFilterRegistration(ReqResFilter reqResFilter) {
		FilterRegistrationBean<ReqResFilter> registration = new FilterRegistrationBean<>(reqResFilter);
		registration.setName(EMBEDDED_FILTER_NAME);
		registration.addUrlPatterns(urlPatterns);
		registration.setOrder(Ordered.LOWEST_PRECEDENCE);
		return registration;
	}
}
