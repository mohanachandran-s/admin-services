package io.mosip.mergedadmin.httpfilter;

import java.util.List;

/**
 * URL prefixes that admin's request filters ({@link HttpFilterConfig}) leave alone, because the
 * service mounted there brings its own filters (embedded PMS: {@code /v1/partnermanager} and
 * {@code /v1/policymanager}). Declared by that service's module configuration; with no such bean
 * (admin alone) the filters run for every request, as before.
 *
 * @param pathPrefixes URL prefixes, without a trailing slash; a request is excluded when its URI
 *                     equals a prefix or starts with the prefix followed by {@code /}
 */
public record HttpFilterExclusions(List<String> pathPrefixes) {

	public HttpFilterExclusions {
		pathPrefixes = List.copyOf(pathPrefixes);
	}

	/**
	 * @param path the decoded request path within the application (the application has no context-path)
	 * @return whether the path is under one of the prefixes
	 */
	public boolean excludes(String path) {
		for (String prefix : pathPrefixes) {
			if (path.equals(prefix) || path.startsWith(prefix + "/")) {
				return true;
			}
		}
		return false;
	}
}
