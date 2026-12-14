/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.io.IOException;
import java.util.Set;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;

/**
 * The exclude filter of the PMS module scan ({@link PmsModuleConfiguration}).
 * <p>
 * The {@link TypeExcludeFilter} is composed, not extended: Boot's filter only
 * consults the registered {@code TypeExcludeFilter} beans (for example the test
 * context's) when its runtime class is exactly {@code TypeExcludeFilter}.
 * <p>
 * It also excludes the classes listed in {@link #EMBEDDED_EXCLUDES}, which the host already provides:
 * <ul>
 * <li>{@code io.mosip.pms.service.PartnerManagementService}: the standalone
 * {@code @SpringBootApplication}; scanned by a host it would add a second
 * auto-configuration import and a second scan;</li>
 * <li>{@code io.mosip.pms.exception.PartnerServiceResponseExceptionHandler}: the global PMS advice of
 * standalone PMS; embedded, {@link PmsEmbeddedExceptionAdvice} applies its handlers
 * to PMS controllers only (DESIGN section 3.2).</li>
 * </ul>
 * <p>
 * It also excludes the merged-only wiring listed in {@link #MERGED_WIRING} (with their nested classes): it lives
 * in this package but is loaded only through {@link PmsModuleImportConfig}'s {@code @Import} or
 * {@code META-INF/spring.factories}, so the module scan must not register its stereotypes
 * ({@link PmsModuleImportConfig}, {@link PmsEmbeddedExceptionAdvice}, {@link PmsMethodNotAllowedAdvice}) a
 * second time (DESIGN section 3.2).
 */
public class PmsModuleScanFilter implements TypeFilter, BeanFactoryAware {

	/** Classes the module scan leaves to the host. */
	public static final Set<String> EMBEDDED_EXCLUDES = Set.of("io.mosip.pms.service.PartnerManagementService",
			"io.mosip.pms.exception.PartnerServiceResponseExceptionHandler");

	/** The merged-only PMS wiring: loaded by {@code @Import} or {@code spring.factories}, never by the module scan. */
	public static final Set<String> MERGED_WIRING = Set.of(PmsAudienceGuardFilter.class.getName(),
			PmsCacheManagerConfig.class.getName(), PmsEmbeddedExceptionAdvice.class.getName(),
			PmsJacksonConfig.class.getName(), PmsLoginContextConfig.class.getName(),
			PmsLoginHandlerMapping.class.getName(), PmsMethodNotAllowedAdvice.class.getName(),
			PmsModuleImportConfig.class.getName(), PmsReqResFilterConfig.class.getName(),
			PmsRootLogoutPostProcessor.class.getName(), PmsSecurityEnvironmentPostProcessor.class.getName(),
			PmsSelfTokenConfig.class.getName(), PmsServiceModuleConfig.class.getName());

	private final TypeExcludeFilter typeExcludeFilter = new TypeExcludeFilter();

	@Override
	public void setBeanFactory(BeanFactory beanFactory) {
		typeExcludeFilter.setBeanFactory(beanFactory);
	}

	@Override
	public boolean match(MetadataReader metadataReader, MetadataReaderFactory metadataReaderFactory)
			throws IOException {
		String className = metadataReader.getClassMetadata().getClassName();
		if (EMBEDDED_EXCLUDES.contains(className) || isMergedWiring(className)) {
			return true;
		}
		return typeExcludeFilter.match(metadataReader, metadataReaderFactory);
	}

	/**
	 * Whether the class is one of {@link #MERGED_WIRING} or nested in one of them.
	 *
	 * @param className the binary class name ({@code Outer$Inner} for a nested class)
	 * @return {@code true} for the merged-only wiring
	 */
	public static boolean isMergedWiring(String className) {
		int nested = className.indexOf('$');
		return MERGED_WIRING.contains(nested < 0 ? className : className.substring(0, nested));
	}

	@Override
	public boolean equals(Object obj) {
		return obj != null && getClass() == obj.getClass();
	}

	@Override
	public int hashCode() {
		return getClass().hashCode();
	}
}
