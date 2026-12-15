package io.mosip.hotlist.config;

import java.util.List;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.info.Info;

/**
 * hotlist's Swagger group in the application's single Swagger UI, modelled on {@code MasterDataSwaggerConfig}.
 * Standalone hotlist shipped its own {@code SwaggerConfig} and {@code OpenApiProperties} (deleted); its group name,
 * title and description were all {@code spring.application.name} ({@code hotlist}), which are the defaults here.
 * <p>
 * {@code /v1/hotlist/swagger-ui.html} and {@code /v1/hotlist/v3/api-docs} are kept by the
 * {@code hotlistActuatorAliasFilter} of {@link HotlistServiceModuleConfig}, which opens this group.
 * <p>
 * Imported only by {@link HotlistModuleImportConfig}.
 */
@Configuration(proxyBeanMethods = false)
public class HotlistSwaggerConfig {

	/** Default group name: standalone hotlist's {@code openapi.group.name}. */
	public static final String DEFAULT_GROUP = "hotlist";

	/** The property holding the group name. */
	public static final String GROUP_PROPERTY = "openapi.group.hotlist.name";

	@Value("${" + GROUP_PROPERTY + ":" + DEFAULT_GROUP + "}")
	private String groupName;

	@Value("${openapi.group.hotlist.paths:" + HotlistServiceModuleConfig.HOTLIST_PREFIX + "/**}")
	private List<String> groupPaths;

	@Value("${openapi.group.hotlist.description:" + DEFAULT_GROUP + "}")
	private String groupDescription;

	/**
	 * @return the hotlist group, with hotlist's own title and description
	 */
	@Bean
	public GroupedOpenApi hotlistGroupedOpenApi() {
		return GroupedOpenApi.builder().group(groupName).pathsToMatch(groupPaths.toArray(new String[0]))
				.addOpenApiCustomizer(openApi -> openApi.setInfo(withHotlistHeader(openApi.getInfo()))).build();
	}

	private Info withHotlistHeader(Info info) {
		Info header = info == null ? new Info() : info;
		return new Info().title(groupName).description(groupDescription).version(header.getVersion())
				.license(header.getLicense()).contact(header.getContact()).termsOfService(header.getTermsOfService());
	}
}
