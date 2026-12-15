package io.mosip.pms.config;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.ServletWebRequest;

import io.mosip.mergedadmin.httpfilter.HttpFilterExclusions;
import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.mergedadmin.security.AdminAudienceCapture;
import io.mosip.mergedadmin.security.ModuleAudienceGuardConfig;
import io.mosip.mergedadmin.security.ModuleAudiencePathRule;
import io.mosip.mergedadmin.web.ModuleActuatorAliasFilter;

/**
 * The two PMS service modules: partner management under
 * {@code mosip.pms.partner.path-prefix} (default {@value PmsApiPathConfig#DEFAULT_PARTNER_PATH_PREFIX})
 * and policy management under {@code mosip.pms.policy.path-prefix} (default
 * {@value PmsApiPathConfig#DEFAULT_POLICY_PATH_PREFIX}). Admin's {@code ApiPathPrefixConfig}
 * applies them (DESIGN ADR-PMS-5); {@link PmsApiPathConfig} registers none when embedded.
 * <p>
 * Imported only by {@link PmsModuleImportConfig}, so it follows that switch; deliberately
 * not a scanned {@code @Configuration}.
 * <p>
 * Unmapped requests under these prefixes get the answer of standalone PMS (Spring's 404
 * problem detail, via {@link PmsEmbeddedExceptionAdvice#handleUnmappedRequest}); without that
 * advice in the context the handler answers {@code null}, so the standard 404 applies. The
 * kernel login of PMS is not mapped here but by {@link PmsLoginContextConfig} (admin's login stays
 * on {@code /v1/admin}).
 */
public class PmsServiceModuleConfig {

	/** Packages of the partner management controllers (every PMS controller package but policy). */
	public static final List<String> PARTNER_CONTROLLER_PACKAGES = List.of("io.mosip.pms.device",
			"io.mosip.pms.oauth", "io.mosip.pms.partner", "io.mosip.pms.user");

	@Bean
	public ServiceModule partnerManagerServiceModule(PmsApiPathConfig pmsApiPathConfig,
			ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice) {
		return new ServiceModule("partnermanager", pmsApiPathConfig.getPartnerPathPrefix(),
				PARTNER_CONTROLLER_PACKAGES, List.of(pmsApiPathConfig.getPartnerPathPrefix()),
				unmappedRequestHandler(exceptionAdvice));
	}

	@Bean
	public ServiceModule policyManagerServiceModule(PmsApiPathConfig pmsApiPathConfig,
			ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice) {
		return new ServiceModule("policymanager", pmsApiPathConfig.getPolicyPathPrefix(),
				List.of(PmsApiPathConfig.POLICY_PACKAGE), List.of(pmsApiPathConfig.getPolicyPathPrefix()),
				unmappedRequestHandler(exceptionAdvice));
	}

	/**
	 * Admin's request filters leave the PMS prefixes alone: PMS registers its own ReqResFilter
	 * there ({@code mosip.pms.reqres-filter.url-patterns}).
	 */
	@Bean
	public HttpFilterExclusions pmsHttpFilterExclusions(PmsApiPathConfig pmsApiPathConfig) {
		return new HttpFilterExclusions(
				List.of(pmsApiPathConfig.getPartnerPathPrefix(), pmsApiPathConfig.getPolicyPathPrefix()));
	}

	/**
	 * The per-path audience check ({@link PmsAudienceGuardFilter}), registered right after the Spring
	 * Security chain ({@code spring.security.filter.order}, default -100) where the auth adapter
	 * authenticates, and so before admin's request filters ({@code HttpFilterConfig}, order 2 and
	 * lowest). Only when {@link PmsSecurityEnvironmentPostProcessor} gave the adapter the audience union and PMS is
	 * the only module with a guard (R3-C3): with the hotlist guard on too, {@code ModuleAudienceGuardConfig}
	 * registers one {@code moduleAudienceGuardFilter} holding {@link #pmsAudiencePathRule} instead.
	 * Admin's rule reads the audience captured before any union ({@code AdminAudienceCapture}), else the one this
	 * module published (R3-C2); both hold the same list.
	 */
	@Bean
	@ConditionalOnProperty(name = PmsSecurityEnvironmentPostProcessor.GUARD_ENABLED, havingValue = "true")
	@ConditionalOnProperty(name = ModuleAudienceGuardConfig.HOTLIST_GUARD, havingValue = "false", matchIfMissing = true)
	public FilterRegistrationBean<PmsAudienceGuardFilter> pmsAudienceGuardFilter(PmsApiPathConfig pmsApiPathConfig,
			@Value("${spring.security.filter.order:-100}") int securityFilterOrder,
			@Value("${" + PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE_VALIDATE + ":true}") boolean pmsValidate,
			@Value("${" + PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE + ":}") List<String> pmsAudience,
			@Value("${" + AdminAudienceCapture.ADMIN_AUDIENCE_VALIDATE + ":${"
					+ PmsSecurityEnvironmentPostProcessor.ADMIN_AUDIENCE_VALIDATE + ":true}}") boolean adminValidate,
			@Value("${" + AdminAudienceCapture.ADMIN_AUDIENCE + ":${" + PmsSecurityEnvironmentPostProcessor.ADMIN_AUDIENCE
					+ ":}}") List<String> adminAudience) {
		PmsAudienceGuardFilter filter = new PmsAudienceGuardFilter(pmsPathPrefixes(pmsApiPathConfig),
				new PmsAudienceGuardFilter.AudienceRule(pmsValidate, pmsAudience),
				new PmsAudienceGuardFilter.AudienceRule(adminValidate, adminAudience));
		FilterRegistrationBean<PmsAudienceGuardFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setOrder(securityFilterOrder + 1);
		return registration;
	}

	/**
	 * PMS's audience rule for the module audience guard ({@code ModuleAudienceGuardConfig}): the PMS paths accept
	 * only PMS's audiences. Only when {@link PmsSecurityEnvironmentPostProcessor} switched the PMS guard on.
	 *
	 * @param pmsApiPathConfig the PMS prefixes
	 * @param pmsValidate      PMS's audience check switch
	 * @param pmsAudience      PMS's allowed audience
	 * @return the PMS rule
	 */
	@Bean
	@ConditionalOnProperty(name = PmsSecurityEnvironmentPostProcessor.GUARD_ENABLED, havingValue = "true")
	public ModuleAudiencePathRule pmsAudiencePathRule(PmsApiPathConfig pmsApiPathConfig,
			@Value("${" + PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE_VALIDATE + ":true}") boolean pmsValidate,
			@Value("${" + PmsSecurityEnvironmentPostProcessor.PMS_AUDIENCE + ":}") List<String> pmsAudience) {
		return new ModuleAudiencePathRule(pmsPathPrefixes(pmsApiPathConfig),
				new PmsAudienceGuardFilter.AudienceRule(pmsValidate, pmsAudience));
	}

	private static List<String> pmsPathPrefixes(PmsApiPathConfig pmsApiPathConfig) {
		return List.of(pmsApiPathConfig.getPartnerPathPrefix(), pmsApiPathConfig.getPolicyPathPrefix());
	}

	/**
	 * Keeps the root {@code /logout} as it was without CSRF ({@link PmsRootLogoutPostProcessor}), only
	 * when {@link PmsSecurityEnvironmentPostProcessor} switched CSRF on for PMS. Static, as a
	 * {@code BeanPostProcessor}.
	 *
	 * @return the logout filter post-processor
	 */
	@Bean
	@ConditionalOnProperty(name = PmsSecurityEnvironmentPostProcessor.ROOT_LOGOUT_WITHOUT_CSRF, havingValue = "true")
	public static PmsRootLogoutPostProcessor pmsRootLogoutPostProcessor() {
		return new PmsRootLogoutPostProcessor();
	}

	/**
	 * Keeps {@code /v1/partnermanager/actuator/{health,info,prometheus}}, {@code /v1/partnermanager/swagger-ui.html}
	 * and {@code /v1/partnermanager/v3/api-docs[/g]} of standalone PMS working on admin's actuator and on the PMS
	 * partner group of the application's single Swagger UI (DESIGN ADR-PMS-4); registered before the Spring
	 * Security chain. Standalone PMS exposed none of these under {@code /v1/policymanager}.
	 */
	@Bean
	public FilterRegistrationBean<ModuleActuatorAliasFilter> pmsActuatorAliasFilter(PmsApiPathConfig pmsApiPathConfig,
			@Value("${spring.security.filter.order:-100}") int securityFilterOrder,
			@Value("${management.endpoints.web.base-path:/actuator}") String actuatorBasePath,
			@Value("${springdoc.api-docs.path:/v3/api-docs}") String apiDocsPath,
			@Value("${springdoc.swagger-ui.path:/swagger-ui.html}") String swaggerUiPath) {
		ModuleActuatorAliasFilter filter = new ModuleActuatorAliasFilter(pmsApiPathConfig.getPartnerPathPrefix(),
				actuatorBasePath, apiDocsPath, swaggerUiPath, SwaggerConfig.PARTNER_GROUP);
		FilterRegistrationBean<ModuleActuatorAliasFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setOrder(securityFilterOrder - 1);
		return registration;
	}

	private static ServiceModule.UnmappedRequestHandler unmappedRequestHandler(
			ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice) {
		return (request, e) -> {
			PmsEmbeddedExceptionAdvice advice = exceptionAdvice.getIfAvailable();
			return advice == null ? null : advice.handleUnmappedRequest(e, new ServletWebRequest(request));
		};
	}
}
