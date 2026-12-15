package io.mosip.pms.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import io.mosip.mergedadmin.security.ModuleAudienceGuardConfig;

/**
 * Embeds partner management (PMS) in admin-service (DESIGN ADR-PMS-1): imports the
 * PMS module wiring ({@link PmsModuleConfiguration}, never scanned by admin) and the
 * PMS URL prefixes ({@link PmsServiceModuleConfig}) and the PMS login ({@link PmsLoginContextConfig}), and the
 * merged-only PMS wiring (DESIGN section 3.2): {@link PmsJacksonConfig}, {@link PmsCacheManagerConfig},
 * {@link PmsReqResFilterConfig}, {@link PmsSelfTokenConfig} and {@link PmsEmbeddedExceptionAdvice}, with
 * {@link PmsMethodNotAllowedAdvice} (R-405), and {@link PmsInjectionConfig}, which gives PMS code its own
 * configuration and ObjectMapper (b20_fix_round A and B), and {@link PmsPolicyAdviceOrderPostProcessor}, which keeps
 * the policy error handler ahead of the kernel's. It also imports the module-neutral {@link ModuleAudienceGuardConfig}
 * (HOTLIST-INTO-ADMIN R3-C1), active only when a module's audience guard is on.
 * <p>
 * Active when {@value #ENABLED_PROPERTY} is {@code true} or absent: the rollback lever, set it
 * to {@code false} to run admin-service without PMS.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = PmsModuleImportConfig.ENABLED_PROPERTY, havingValue = "true", matchIfMissing = true)
@Import({ PmsModuleConfiguration.class, PmsServiceModuleConfig.class, PmsLoginContextConfig.class,
		PmsJacksonConfig.class, PmsCacheManagerConfig.class, PmsReqResFilterConfig.class, PmsSelfTokenConfig.class,
		PmsEmbeddedExceptionAdvice.class, PmsMethodNotAllowedAdvice.class, PmsInjectionConfig.class,
		ModuleAudienceGuardConfig.class })
public class PmsModuleImportConfig {

	/** Switch of the embedded PMS module (default {@code true}). */
	public static final String ENABLED_PROPERTY = "mosip.admin.module.pms.enabled";

	/** @return the post-processor that keeps the PMS policy error handler first */
	@Bean
	public static PmsPolicyAdviceOrderPostProcessor pmsPolicyAdviceOrderPostProcessor() {
		return new PmsPolicyAdviceOrderPostProcessor();
	}
}
