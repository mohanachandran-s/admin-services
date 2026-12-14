package io.mosip.mergedadmin.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriUtils;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Keeps the operational URLs of a module merged into admin-service (PMS-INTO-ADMIN, DESIGN ADR-PMS-4,
 * actuator_exposure and swagger) working under the module's own prefix:
 * <ul>
 * <li>{@code GET <prefix>/actuator/health[/**]}, {@code /info} and {@code /prometheus} are forwarded to admin's
 * actuator ({@code management.endpoints.web.base-path}); every other actuator path under the prefix is left
 * unmapped, so it answers 404 as any unmapped path of the module (decided: health, info and prometheus only);</li>
 * <li>{@code GET <prefix>/swagger-ui.html} redirects to the single Swagger UI of the application with the
 * module's group selected ({@code urls.primaryName}), as {@code /v1/masterdata/swagger-ui.html} does;</li>
 * <li>{@code GET <prefix>/v3/api-docs} is forwarded to the module's group and
 * {@code GET <prefix>/v3/api-docs/<g>} to group (or swagger-config) {@code <g>} of the application's api-docs.</li>
 * </ul>
 * Registered before the Spring Security chain, so the forwarded request is authorised on admin's path.
 */
public class ModuleActuatorAliasFilter extends OncePerRequestFilter {

	/** The actuator endpoints a module keeps under its own prefix. */
	static final List<String> ALIASED_ENDPOINTS = List.of("health", "info", "prometheus");

	private static final String ACTUATOR = "/actuator/";

	private static final String SWAGGER_UI = "/swagger-ui.html";

	private static final String API_DOCS = "/v3/api-docs";

	private final String prefix;

	private final String actuatorBasePath;

	private final String apiDocsPath;

	private final String swaggerUiIndex;

	private final String group;

	/**
	 * @param prefix           the module's path prefix, for example {@code /v1/partnermanager}
	 * @param actuatorBasePath admin's actuator base path ({@code management.endpoints.web.base-path})
	 * @param apiDocsPath      the application's api-docs path ({@code springdoc.api-docs.path})
	 * @param swaggerUiPath    the application's Swagger UI path ({@code springdoc.swagger-ui.path})
	 * @param group            the module's springdoc group
	 */
	public ModuleActuatorAliasFilter(String prefix, String actuatorBasePath, String apiDocsPath, String swaggerUiPath,
			String group) {
		this.prefix = prefix;
		this.actuatorBasePath = actuatorBasePath;
		this.apiDocsPath = apiDocsPath;
		if (swaggerUiPath == null) {
			this.swaggerUiIndex = null;
		} else {
			String uiRoot = swaggerUiPath.substring(0, swaggerUiPath.lastIndexOf('/'));
			this.swaggerUiIndex = uiRoot + "/swagger-ui/index.html?urls.primaryName="
					+ UriUtils.encodeQueryParam(group, StandardCharsets.UTF_8);
		}
		this.group = group;
	}

	/**
	 * A filter that keeps only {@code <prefix>/actuator/{health[/**],info,prometheus}} of a module; its Swagger UI
	 * and api-docs paths are left to the module's own configuration (masterdata: {@code MasterDataSwaggerConfig}).
	 *
	 * @param prefix           the module's path prefix, for example {@code /v1/masterdata}
	 * @param actuatorBasePath admin's actuator base path ({@code management.endpoints.web.base-path})
	 * @return the filter
	 */
	public static ModuleActuatorAliasFilter actuatorOnly(String prefix, String actuatorBasePath) {
		return new ModuleActuatorAliasFilter(prefix, actuatorBasePath, null, null, null);
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !HttpMethod.GET.matches(request.getMethod()) || !path(request).startsWith(prefix + "/");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String rest = path(request).substring(prefix.length());
		if (swaggerUiIndex != null && SWAGGER_UI.equals(rest)) {
			response.sendRedirect(swaggerUiIndex);
			return;
		}
		String target = target(rest);
		if (target == null) {
			chain.doFilter(request, response);
			return;
		}
		request.getRequestDispatcher(target).forward(request, response);
	}

	/**
	 * @param rest the path after the module's prefix
	 * @return the forward target, or {@code null} when the path is not an alias
	 */
	private String target(String rest) {
		if (rest.startsWith(ACTUATOR)) {
			String endpoint = rest.substring(ACTUATOR.length());
			String name = endpoint.contains("/") ? endpoint.substring(0, endpoint.indexOf('/')) : endpoint;
			boolean aliased = ALIASED_ENDPOINTS.contains(name) && (name.equals(endpoint) || "health".equals(name));
			return aliased ? actuatorBasePath + "/" + endpoint : null;
		}
		if (apiDocsPath == null) {
			return null;
		}
		if (API_DOCS.equals(rest)) {
			return apiDocsPath + "/" + group;
		}
		if (rest.startsWith(API_DOCS + "/") && rest.length() > API_DOCS.length() + 1) {
			return apiDocsPath + rest.substring(API_DOCS.length());
		}
		return null;
	}

	private static String path(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}
}
