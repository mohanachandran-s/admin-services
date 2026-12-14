package io.mosip.mergedadmin.openapi;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.customizers.SpringDocCustomizers;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.providers.SpringDocProviders;
import org.springdoc.core.service.AbstractRequestService;
import org.springdoc.core.service.GenericResponseService;
import org.springdoc.core.service.OpenAPIService;
import org.springdoc.core.service.OperationService;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.mosip.pms.config.PmsApiPathConfig;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;

/**
 * Configuration class for swagger config
 * <p>
 * The application's single OpenAPI description and Swagger UI. Each merged service contributes its
 * own Swagger group from its own package (admin: {@code AdminSwaggerConfig}, masterdata:
 * {@code MasterDataSwaggerConfig}); springdoc picks up every {@code GroupedOpenApi} bean, so a
 * merged service adds its group without editing this class.
 * </p>
 * 
 * @author Srinivasan
 * @since 1.0.0
 * @author Govindaraj Velu
 * @implSpec upgrade the Swagger2.0 to OpenAPI (Swagger3.0)
 *
 */
@Configuration
public class SwaggerConfig {
	
	private static final Logger logger = LoggerFactory.getLogger(SwaggerConfig.class);

	@Autowired
	private OpenApiProperties openApiProperties;

	@Bean
    public OpenAPI openApi() {
		OpenAPI api = new OpenAPI()
                .components(new Components())
                .info(new Info()
                		.title(openApiProperties.getInfo().getTitle())
                		.version(openApiProperties.getInfo().getVersion())
                		.description(openApiProperties.getInfo().getDescription())
                		.license(new License()
                				.name(openApiProperties.getInfo().getLicense().getName())
                				.url(openApiProperties.getInfo().getLicense().getUrl())));
			
			openApiProperties.getService().getServers().forEach(server -> {
				api.addServersItem(new Server().description(server.getDescription()).url(server.getUrl()));
			});
			logger.info("swagger open api bean is ready");
		return api;
    }


	/**
	 * The application's ungrouped api-docs ({@code springdoc.api-docs.path}, {@code /v1/admin/v3/api-docs}).
	 * With PMS embedded, it leaves out the PMS paths, which PMS documents in its own partner and policy groups,
	 * so that it documents exactly what it documented before PMS was merged (DESIGN ADR-PMS-4, swagger): the
	 * paths are left out before the operations and schemas are built, so the operation ids and the schemas of
	 * admin and masterdata stay as they were. Without PMS it is springdoc's default resource. Replaces springdoc's
	 * {@code openApiResource} ({@code @ConditionalOnMissingBean}).
	 */
	@Bean
	public OpenApiWebMvcResource openApiResource(ObjectFactory<OpenAPIService> openAPIBuilderObjectFactory,
			AbstractRequestService requestBuilder, GenericResponseService responseBuilder,
			OperationService operationParser, SpringDocConfigProperties springDocConfigProperties,
			SpringDocProviders springDocProviders, SpringDocCustomizers springDocCustomizers,
			ObjectProvider<PmsApiPathConfig> pmsApiPathConfig) {
		PmsApiPathConfig pms = pmsApiPathConfig.getIfAvailable();
		List<String> excluded = pms == null ? List.of()
				: List.of(pms.getPartnerPathPrefix(), pms.getPolicyPathPrefix());
		return new UngroupedApiDocsResource(openAPIBuilderObjectFactory, requestBuilder, responseBuilder,
				operationParser, springDocConfigProperties, springDocProviders, springDocCustomizers, excluded);
	}

	/** springdoc's default api-docs resource without the paths under the excluded prefixes. */
	static final class UngroupedApiDocsResource extends OpenApiWebMvcResource {

		private final List<String> excludedPrefixes;

		UngroupedApiDocsResource(ObjectFactory<OpenAPIService> openAPIBuilderObjectFactory,
				AbstractRequestService requestBuilder, GenericResponseService responseBuilder,
				OperationService operationParser, SpringDocConfigProperties springDocConfigProperties,
				SpringDocProviders springDocProviders, SpringDocCustomizers springDocCustomizers,
				List<String> excludedPrefixes) {
			super(openAPIBuilderObjectFactory, requestBuilder, responseBuilder, operationParser,
					springDocConfigProperties, springDocProviders, springDocCustomizers);
			this.excludedPrefixes = excludedPrefixes;
		}

		@Override
		protected boolean isPathToMatch(String operationPath) {
			return excludedPrefixes.stream().noneMatch(
					prefix -> operationPath.equals(prefix) || operationPath.startsWith(prefix + "/"))
					&& super.isPathToMatch(operationPath);
		}
	}
}
