/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.test.support;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.mergedadmin.web.ApiPathPrefixConfig;
import io.mosip.pms.config.PmsApiPathConfig;
import io.mosip.pms.config.PmsCacheManagerConfig;
import io.mosip.pms.config.PmsEmbeddedExceptionAdvice;
import io.mosip.pms.config.PmsInjectionConfig;
import io.mosip.pms.config.PmsServiceModuleConfig;

/**
 * PMS-INTO-ADMIN (DESIGN section 3.5, OQ-2): test support for the PMS-only test contexts
 * ({@code io.mosip.pms.test.PartnerManagementServiceTest}, picked up by its {@code io.mosip.pms.*} component scan,
 * and {@code io.mosip.pms.policy.test.PolicyServiceTest}, which imports it). Admin's applications never scan
 * {@code io.mosip.pms}. In admin-service the PMS module is wired by {@code PmsModuleImportConfig} and the host; these
 * PMS-only contexts have neither, so this configuration supplies the same pieces:
 * <ul>
 * <li>{@link #testCompatCacheManagerAlias()}: {@code pmsCacheManager} as an alias of Boot's {@code cacheManager}
 * (merged: {@link PmsCacheManagerConfig}; covered by
 * {@code FullApplicationContextWithPmsTest#pmsCacheManagerIsSeparate}).</li>
 * <li>{@link PmsInjectionConfig}: PMS code reads {@code pms.<key>} of the one test configuration before
 * {@code <key>}, as in production (merged: imported by {@code PmsModuleImportConfig}).</li>
 * <li>{@link ApiPathPrefixConfig}: the host's per-module controller path prefixes (merged: imported by the host
 * application; covered by {@code FullApplicationContextWithPmsTest#pmsControllersAreServedUnderThePartnerAndPolicyPrefixes}).</li>
 * <li>{@link io.mosip.mergedadmin.web.AntPathMatcherConfig}: the host's {@code antPathMatcher} bean, which PMS uses
 * (merged: scanned by the host application; covered by
 * {@code FullApplicationContextWithPmsTest#adminKeepsItsAntPathMatcher}).</li>
 * <li>{@link #partnerManagerServiceModule} and {@link #policyManagerServiceModule}: the real
 * {@link PmsServiceModuleConfig} modules; the partner one also routes the kernel login controllers
 * ({@value PmsApiPathConfig#AUTH_CODE_FLOW_PROXY_PACKAGE}), which the merged service serves from the
 * {@code PmsLoginContextConfig} child context through {@code PmsLoginHandlerMapping} (covered by
 * {@code PmsLoginRoutingTest}).</li>
 * </ul>
 */
@TestConfiguration(proxyBeanMethods = false)
@Import({ ApiPathPrefixConfig.class, io.mosip.mergedadmin.web.AntPathMatcherConfig.class, PmsInjectionConfig.class })
public class PmsTestCompatConfig {

	/** Name of the cache manager Boot's cache auto-configuration registers. */
	public static final String BOOT_CACHE_MANAGER = "cacheManager";

	private static final PmsServiceModuleConfig MODULES = new PmsServiceModuleConfig();

	/**
	 * Registers {@code pmsCacheManager} as an alias of {@code cacheManager} once all bean definitions are known,
	 * unless the context has no Boot cache manager or already defines {@code pmsCacheManager}.
	 *
	 * @return the alias post-processor
	 */
	@Bean
	public static BeanFactoryPostProcessor testCompatCacheManagerAlias() {
		return beanFactory -> {
			if (beanFactory.containsBeanDefinition(BOOT_CACHE_MANAGER)
					&& !beanFactory.containsBean(PmsCacheManagerConfig.PMS_CACHE_MANAGER)) {
				beanFactory.registerAlias(BOOT_CACHE_MANAGER, PmsCacheManagerConfig.PMS_CACHE_MANAGER);
			}
		};
	}

	/**
	 * The real partner module plus the kernel login controllers' package.
	 *
	 * @param pmsApiPathConfig the PMS path prefixes
	 * @param exceptionAdvice  the PMS exception advice, if any
	 * @return the partner service module
	 */
	@Bean
	public ServiceModule partnerManagerServiceModule(PmsApiPathConfig pmsApiPathConfig,
			ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice) {
		ServiceModule real = MODULES.partnerManagerServiceModule(pmsApiPathConfig, exceptionAdvice);
		List<String> packages = new ArrayList<>(real.controllerPackages());
		packages.add(PmsApiPathConfig.AUTH_CODE_FLOW_PROXY_PACKAGE);
		return new ServiceModule(real.name(), real.urlPrefix(), List.copyOf(packages), real.unmappedPathPrefixes(),
				real.unmappedRequestHandler());
	}

	/**
	 * The real policy module.
	 *
	 * @param pmsApiPathConfig the PMS path prefixes
	 * @param exceptionAdvice  the PMS exception advice, if any
	 * @return the policy service module
	 */
	@Bean
	public ServiceModule policyManagerServiceModule(PmsApiPathConfig pmsApiPathConfig,
			ObjectProvider<PmsEmbeddedExceptionAdvice> exceptionAdvice) {
		return MODULES.policyManagerServiceModule(pmsApiPathConfig, exceptionAdvice);
	}
}
