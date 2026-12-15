package io.mosip.hotlist.config;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.ServletWebRequest;

import io.mosip.hotlist.exception.HotlistExceptionHandler;
import io.mosip.mergedadmin.httpfilter.HttpFilterExclusions;
import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.mergedadmin.security.AudienceCheck;
import io.mosip.mergedadmin.security.ModuleAudiencePathRule;
import io.mosip.mergedadmin.web.ModuleActuatorAliasFilter;

/**
 * The hotlist service module: its controllers are served under {@value #HOTLIST_PREFIX}, the context path of
 * standalone hotlist-service. Modelled on {@code MasterdataServiceModuleConfig} and {@code PmsServiceModuleConfig}.
 * <p>
 * Imported only by {@link HotlistModuleImportConfig}, so it follows that switch; deliberately not a scanned
 * {@code @Configuration}.
 */
public class HotlistServiceModuleConfig {

	/** URL prefix of the hotlist APIs (standalone hotlist's {@code server.servlet.context-path}). */
	public static final String HOTLIST_PREFIX = "/v1/hotlist";

	/** Package of the hotlist controllers. */
	public static final String CONTROLLER_PACKAGE = "io.mosip.hotlist.controller";

	/**
	 * An unmapped request under {@value #HOTLIST_PREFIX} gets the answer standalone hotlist gave it: its
	 * {@link HotlistExceptionHandler} handling Spring's {@code NoResourceFoundException}, with HTTP 200.
	 *
	 * @param exceptionHandler the hotlist exception handler
	 * @return the hotlist service module
	 */
	@Bean
	public ServiceModule hotlistServiceModule(ObjectProvider<HotlistExceptionHandler> exceptionHandler) {
		return new ServiceModule("hotlist", HOTLIST_PREFIX, List.of(CONTROLLER_PACKAGE), List.of(HOTLIST_PREFIX),
				(request, e) -> {
					HotlistExceptionHandler handler = exceptionHandler.getIfAvailable();
					return handler == null ? null : handler.handleUnmappedRequest(e, new ServletWebRequest(request));
				});
	}

	/**
	 * Admin's request filters ({@code HttpFilterConfig}) leave {@value #HOTLIST_PREFIX} alone: standalone hotlist
	 * had none of them.
	 *
	 * @return the hotlist prefix to exclude
	 */
	@Bean
	public HttpFilterExclusions hotlistHttpFilterExclusions() {
		return new HttpFilterExclusions(List.of(HOTLIST_PREFIX));
	}

	/**
	 * The hotlist audience rule (user decision "Hotlist rule", DESIGN section 4a): requests under
	 * {@value #HOTLIST_PREFIX} accept only the hotlist audiences ({@code mosip.hotlist.auth.allowed-audiences}), and
	 * the module audience guard gives every other path its own module's rule, so a hotlist caller gets 401 there.
	 * Only when {@link HotlistSecurityEnvironmentPostProcessor} switched the hotlist guard on.
	 *
	 * @param validate the hotlist audience check switch
	 * @param audience the hotlist allowed audience
	 * @return the hotlist rule
	 */
	@Bean
	@ConditionalOnProperty(name = HotlistSecurityEnvironmentPostProcessor.GUARD_ENABLED, havingValue = "true")
	public ModuleAudiencePathRule hotlistAudiencePathRule(
			@Value("${" + HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE_VALIDATE + ":true}") boolean validate,
			@Value("${" + HotlistSecurityEnvironmentPostProcessor.HOTLIST_AUDIENCE + ":}") List<String> audience) {
		return new ModuleAudiencePathRule(List.of(HOTLIST_PREFIX), AudienceCheck.of(validate, audience));
	}

	/**
	 * Keeps {@code /v1/hotlist/actuator/{health,info,prometheus}}, {@code /v1/hotlist/swagger-ui.html} and
	 * {@code /v1/hotlist/v3/api-docs} of standalone hotlist working on admin's actuator and on the hotlist group of
	 * the application's single Swagger UI, as {@code pmsActuatorAliasFilter} does for PMS. Registered before the
	 * Spring Security chain.
	 *
	 * @param securityFilterOrder the order of the Spring Security filter chain
	 * @param actuatorBasePath    admin's actuator base path
	 * @param apiDocsPath         the application's api-docs path
	 * @param swaggerUiPath       the application's Swagger UI path
	 * @param group               the hotlist Swagger group ({@link HotlistSwaggerConfig})
	 * @return the filter registration
	 */
	@Bean
	public FilterRegistrationBean<ModuleActuatorAliasFilter> hotlistActuatorAliasFilter(
			@Value("${spring.security.filter.order:-100}") int securityFilterOrder,
			@Value("${management.endpoints.web.base-path:/actuator}") String actuatorBasePath,
			@Value("${springdoc.api-docs.path:/v3/api-docs}") String apiDocsPath,
			@Value("${springdoc.swagger-ui.path:/swagger-ui.html}") String swaggerUiPath,
			@Value("${" + HotlistSwaggerConfig.GROUP_PROPERTY + ":" + HotlistSwaggerConfig.DEFAULT_GROUP + "}") String group) {
		ModuleActuatorAliasFilter filter = new ModuleActuatorAliasFilter(HOTLIST_PREFIX, actuatorBasePath, apiDocsPath,
				swaggerUiPath, group);
		FilterRegistrationBean<ModuleActuatorAliasFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setOrder(securityFilterOrder - 1);
		return registration;
	}
}
