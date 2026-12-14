package io.mosip.mergedadmin.httpfilter;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.web.util.UrlPathHelper;

/**
 * Runs a filter for every request except those under the {@link HttpFilterExclusions} prefixes,
 * which pass straight down the chain. The path compared is the decoded path within the application
 * ({@link UrlPathHelper}), the one the request is routed by and the servlet container matches filter URL patterns
 * against.
 */
public class PathExcludingFilter implements Filter {

	private final Filter delegate;

	private final List<HttpFilterExclusions> exclusions;

	public PathExcludingFilter(Filter delegate, List<HttpFilterExclusions> exclusions) {
		this.delegate = delegate;
		this.exclusions = List.copyOf(exclusions);
	}

	@Override
	public void init(FilterConfig filterConfig) throws ServletException {
		delegate.init(filterConfig);
	}

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (request instanceof HttpServletRequest httpRequest && isExcluded(UrlPathHelper.defaultInstance.getPathWithinApplication(httpRequest))) {
			chain.doFilter(request, response);
			return;
		}
		delegate.doFilter(request, response, chain);
	}

	@Override
	public void destroy() {
		delegate.destroy();
	}

	/** @return the wrapped filter */
	public Filter getDelegate() {
		return delegate;
	}

	private boolean isExcluded(String path) {
		for (HttpFilterExclusions exclusion : exclusions) {
			if (exclusion.excludes(path)) {
				return true;
			}
		}
		return false;
	}
}
