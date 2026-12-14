/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.config;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.pms.common.util.PMSLogger;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;

/**
 * OpenAPI configuration of the merged partner management service: two
 * springdoc groups of the host's {@link OpenAPI}, {@value #PARTNER_GROUP} (partner
 * APIs) and {@value #POLICY_GROUP} (policy APIs, merged from
 * policy-management-service).
 * <p>
 * The documented paths already carry the API prefix (see
 * {@link PmsApiPathConfig}), so each configured server URL is published as its
 * host root only; otherwise "try it out" would double the prefix.
 */
@Configuration("pmsSwaggerConfig")
public class SwaggerConfig {
	private static final Logger logger = PMSLogger.getLogger(SwaggerConfig.class);

	/** Name of the partner API group. */
	public static final String PARTNER_GROUP = "partner";

	/** Name of the policy API group. */
	public static final String POLICY_GROUP = "policy";

	/** Title of the partner API group, as standalone PMS's {@code openapi.info.title} was. */
	static final String PARTNER_TITLE = "openapi.partnerManagementService.info.title";

	/** Description of the partner API group, as standalone PMS's {@code openapi.info.description} was. */
	static final String PARTNER_DESCRIPTION = "openapi.partnerManagementService.info.description";

	@Autowired
	private OpenApiProperties openApiProperties;

	@Autowired
	private PmsApiPathConfig pmsApiPathConfig;

	@Autowired
	private PmsPropertyResolver pmsPropertyResolver;

	/**
	 * Partner API group: every path under the partner prefix, with its own title
	 * and description ({@value #PARTNER_TITLE}, {@value #PARTNER_DESCRIPTION},
	 * read from the PMS configuration) instead of the host's.
	 *
	 * @return the partner group
	 */
	@Bean
	public GroupedOpenApi partnerGroupedOpenApi() {
		List<Server> servers = partnerServers();
		InfoProperty partnerInfo = new InfoProperty();
		partnerInfo.setTitle(pmsPropertyResolver.getProperty(PARTNER_TITLE));
		partnerInfo.setDescription(pmsPropertyResolver.getProperty(PARTNER_DESCRIPTION));
		return GroupedOpenApi.builder().group(PARTNER_GROUP)
				.pathsToMatch(pmsApiPathConfig.getPartnerPathPrefix() + "/**")
				.addOpenApiCustomizer(api -> {
					replaceServers(api, servers);
					replaceTitle(api, partnerInfo);
				}).build();
	}

	/**
	 * Policy API group: every path under the policy prefix.
	 *
	 * @return the policy group
	 */
	@Bean
	public GroupedOpenApi policyGroupedOpenApi() {
		List<Server> servers = policyServers();
		PolicyManagementService policy = openApiProperties.getPolicyManagementService();
		InfoProperty policyInfo = null == policy ? null : policy.getInfo();
		return GroupedOpenApi.builder().group(POLICY_GROUP)
				.pathsToMatch(pmsApiPathConfig.getPolicyPathPrefix() + "/**")
				.addOpenApiCustomizer(api -> {
					replaceServers(api, servers);
					replaceTitle(api, policyInfo);
				}).build();
	}

	private List<Server> partnerServers() {
		PartnerManagementService partner = openApiProperties.getPartnerManagementService();
		return toHostRootServers(null == partner ? null : partner.getServers());
	}

	private List<Server> policyServers() {
		PolicyManagementService policy = openApiProperties.getPolicyManagementService();
		return toHostRootServers(null == policy ? null : policy.getServers());
	}

	/**
	 * Replaces the servers of a group's OpenAPI document when servers are
	 * configured for the group; keeps the default ones otherwise.
	 *
	 * @param api     the group's OpenAPI document
	 * @param servers the servers configured for the group
	 */
	static void replaceServers(OpenAPI api, List<Server> servers) {
		if (!servers.isEmpty()) {
			api.setServers(new ArrayList<>(servers));
		}
	}

	/**
	 * Gives a group its own title and description (as the former
	 * policy-management-service had) on a copy of the shared {@link Info}; keeps
	 * the shared info when none is configured.
	 *
	 * @param api  the group's OpenAPI document
	 * @param info the group's configured info, may be null
	 */
	static void replaceTitle(OpenAPI api, InfoProperty info) {
		if (null == info || (null == info.getTitle() && null == info.getDescription())) {
			return;
		}
		Info shared = api.getInfo();
		Info own = new Info();
		if (null != shared) {
			own.version(shared.getVersion()).license(shared.getLicense()).contact(shared.getContact())
					.termsOfService(shared.getTermsOfService());
		}
		own.title(null != info.getTitle() ? info.getTitle() : null == shared ? null : shared.getTitle());
		own.description(null != info.getDescription() ? info.getDescription()
				: null == shared ? null : shared.getDescription());
		api.setInfo(own);
	}

	/**
	 * Converts configured servers to OpenAPI servers whose URL is the host root.
	 *
	 * @param configured servers from {@code openapi.*.servers}, may be null
	 * @return the OpenAPI servers, never null
	 */
	static List<Server> toHostRootServers(List<io.mosip.pms.config.Server> configured) {
		List<Server> servers = new ArrayList<>();
		if (null == configured) {
			return servers;
		}
		configured.forEach(server -> servers
				.add(new Server().description(server.getDescription()).url(toHostRoot(server.getUrl()))));
		return servers;
	}

	/**
	 * Strips the path, query and fragment from a URL, e.g.
	 * {@code https://api.example.org/v1/partnermanager} becomes
	 * {@code https://api.example.org}. A value that is not an absolute URL is
	 * returned unchanged.
	 *
	 * @param url the configured server URL
	 * @return the host root of the URL
	 */
	static String toHostRoot(String url) {
		if (null == url || url.isBlank()) {
			return url;
		}
		try {
			URI uri = URI.create(url.trim());
			if (null == uri.getScheme() || null == uri.getRawAuthority()) {
				return url;
			}
			return uri.getScheme() + "://" + uri.getRawAuthority();
		} catch (IllegalArgumentException e) {
			logger.warn("Swagger open api, server url is not a valid URI, kept as configured: " + url);
			return url;
		}
	}
}
