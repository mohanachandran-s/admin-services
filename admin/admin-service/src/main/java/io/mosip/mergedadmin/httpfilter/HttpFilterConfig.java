package io.mosip.mergedadmin.httpfilter;

import java.util.List;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.CommonsRequestLoggingFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * Request filters for the merged application, moved unchanged from admin-service's CommonConfig
 * (same bean names, same order).
 * <p>
 * Both are registered without a URL pattern, so they run for every request. Today that is right:
 * admin's and masterdata's response-body advices read the request body cached by
 * {@link ReqResFilter} (masterdata's own copy of these filters was removed at the merge). When
 * another service is merged and does not need them, register them for the admin and masterdata
 * URL prefixes only instead of every request.
 * </p>
 * <p>
 * A merged service with its own filters declares {@link HttpFilterExclusions} (embedded PMS: its
 * two prefixes); both filters then pass requests under those prefixes straight down the chain.
 * Without such a declaration (admin alone) the filters are exactly the pre-merge ones.
 * </p>
 */
@Configuration
public class HttpFilterConfig {

	private final List<HttpFilterExclusions> exclusions;

	public HttpFilterConfig(ObjectProvider<HttpFilterExclusions> exclusions) {
		this.exclusions = exclusions.orderedStream().toList();
	}

	@Bean
	public CommonsRequestLoggingFilter logFilter() {
		CommonsRequestLoggingFilter filter = exclusions.isEmpty() ? new CommonsRequestLoggingFilter()
				: new CommonsRequestLoggingFilter() {
					@Override
					protected boolean shouldNotFilter(HttpServletRequest request) {
						return isExcluded(UrlPathHelper.defaultInstance.getPathWithinApplication(request));
					}
				};
		filter.setIncludeQueryString(true);
		filter.setIncludePayload(true);
		filter.setMaxPayloadLength(10000);
		filter.setIncludeHeaders(false);
		filter.setAfterMessagePrefix("REQUEST DATA : ");
		return filter;
	}

	@Bean
	public FilterRegistrationBean<Filter> registerReqResFilter() {
		FilterRegistrationBean<Filter> filterRegistrationBean = new FilterRegistrationBean<>();
		filterRegistrationBean.setFilter(getReqResFilter());
		filterRegistrationBean.setOrder(2);
		return filterRegistrationBean;
	}

	@Bean
	public Filter getReqResFilter() {
		return exclusions.isEmpty() ? new ReqResFilter() : new PathExcludingFilter(new ReqResFilter(), exclusions);
	}

	private boolean isExcluded(String path) {
		return exclusions.stream().anyMatch(exclusion -> exclusion.excludes(path));
	}
}
