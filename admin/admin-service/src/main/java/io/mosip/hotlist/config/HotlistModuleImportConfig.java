package io.mosip.hotlist.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import io.mosip.kernel.core.retry.RetryAspect;
import io.mosip.kernel.core.retry.RetryConfig;
import io.mosip.kernel.core.retry.RetryListenerImpl;
import io.mosip.kernel.core.util.RetryUtil;
import io.mosip.mergedadmin.security.ModuleAudienceGuardConfig;

/**
 * Embeds hotlist in admin-service (DESIGN section 2, option A): imports the hotlist module wiring
 * ({@link HotlistModuleConfiguration}, never scanned by admin), the URL prefix ({@link HotlistServiceModuleConfig}),
 * the {@code mosip_hotlist} JPA stack ({@link HotlistDataSourceConfig}), the Swagger group
 * ({@link HotlistSwaggerConfig}), the hotlist JSON mapper ({@link HotlistJacksonConfig}) and the kernel retry classes that standalone hotlist imported for
 * {@code @WithRetry} ({@code HotlistEventHandler}, {@code RestHelper}), and the module audience guard
 * ({@link ModuleAudienceGuardConfig}, R3-C1), which holds the hotlist rule once
 * {@link HotlistSecurityEnvironmentPostProcessor} switched it on.
 * <p>
 * Active when {@value #ENABLED_PROPERTY} is {@code true} or absent: the rollback lever, set it to
 * {@code false} to run admin-service without hotlist.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = HotlistModuleImportConfig.ENABLED_PROPERTY, havingValue = "true", matchIfMissing = true)
@Import({ HotlistModuleConfiguration.class, HotlistServiceModuleConfig.class, HotlistDataSourceConfig.class,
		HotlistSwaggerConfig.class, HotlistJacksonConfig.class, RetryConfig.class, RetryUtil.class, RetryListenerImpl.class, RetryAspect.class,
		ModuleAudienceGuardConfig.class })
public class HotlistModuleImportConfig {

	/** Switch of the embedded hotlist module (default {@code true}). */
	public static final String ENABLED_PROPERTY = "mosip.admin.module.hotlist.enabled";
}
