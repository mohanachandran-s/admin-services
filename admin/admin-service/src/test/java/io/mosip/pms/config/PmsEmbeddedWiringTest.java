/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;

import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.pms.exception.PartnerServiceResponseExceptionHandler;
import io.mosip.pms.service.PartnerManagementService;

/**
 * PMS-INTO-ADMIN: the module scan filter always leaves the host-provided classes and the merged-only wiring out
 * (PMS runs only inside admin-service, DESIGN section 3.2), and {@link PmsApiPathConfig} holds the prefixes that
 * the PMS {@link ServiceModule} beans register (ADR-PMS-5).
 */
public class PmsEmbeddedWiringTest {

	private final MetadataReaderFactory readers = new CachingMetadataReaderFactory();

	private boolean excludes(PmsModuleScanFilter filter, Class<?> type) throws IOException {
		return filter.match(readers.getMetadataReader(type.getName()), readers);
	}

	@Test
	public void scanFilterLeavesHostProvidedClassesOut() throws IOException {
		PmsModuleScanFilter filter = new PmsModuleScanFilter();
		assertTrue(excludes(filter, PartnerManagementService.class));
		assertTrue(excludes(filter, PartnerServiceResponseExceptionHandler.class));
		assertFalse(excludes(filter, PmsApiPathConfig.class));
		assertFalse(excludes(filter, PmsModuleConfiguration.class));
	}

	@Test
	public void scanFilterLeavesMergedWiringOut() throws IOException {
		PmsModuleScanFilter filter = new PmsModuleScanFilter();
		assertEquals(13, PmsModuleScanFilter.MERGED_WIRING.size());
		assertTrue(excludes(filter, PmsModuleImportConfig.class));
		assertTrue(excludes(filter, PmsEmbeddedExceptionAdvice.class));
		assertTrue(excludes(filter, PmsMethodNotAllowedAdvice.class));
		assertTrue(excludes(filter, PmsAudienceGuardFilter.AudienceRule.class));
		assertTrue(PmsModuleScanFilter.isMergedWiring(PmsJacksonConfig.class.getName()));
		assertFalse(PmsModuleScanFilter.isMergedWiring(PmsJacksonConfig.class.getName() + "X"));
		assertFalse(PmsModuleScanFilter.isMergedWiring(PmsApiPathConfig.class.getName()));
	}

	@Test
	public void scanFilterConsultsRegisteredTypeExcludeFilters() throws IOException {
		DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
		beanFactory.registerSingleton("excludeApiPathConfig", new TypeExcludeFilter() {
			@Override
			public boolean match(MetadataReader reader, MetadataReaderFactory factory) {
				return PmsApiPathConfig.class.getName().equals(reader.getClassMetadata().getClassName());
			}
		});
		PmsModuleScanFilter filter = new PmsModuleScanFilter();
		filter.setBeanFactory(beanFactory);
		assertTrue(excludes(filter, PmsApiPathConfig.class));
		assertFalse(excludes(filter, PmsModuleConfiguration.class));
	}

	@Test
	public void scanFilterInstancesAreEqual() {
		assertEquals(new PmsModuleScanFilter(), new PmsModuleScanFilter());
		assertEquals(new PmsModuleScanFilter().hashCode(), new PmsModuleScanFilter().hashCode());
		assertNotEquals(new PmsModuleScanFilter(), new TypeExcludeFilter());
		assertNotEquals(new PmsModuleScanFilter(), null);
	}

	@Test
	@SuppressWarnings("unchecked")
	public void apiPathConfigPrefixesAreRegisteredByTheServiceModules() {
		assertFalse(WebMvcConfigurer.class.isAssignableFrom(PmsApiPathConfig.class));
		PmsApiPathConfig pathConfig = new PmsApiPathConfig("/v9/partner", "/v9/policy");
		ObjectProvider<PmsEmbeddedExceptionAdvice> advice = Mockito.mock(ObjectProvider.class);
		PmsServiceModuleConfig modules = new PmsServiceModuleConfig();

		ServiceModule partner = modules.partnerManagerServiceModule(pathConfig, advice);
		assertEquals("/v9/partner", partner.urlPrefix());
		assertEquals(List.of("/v9/partner"), partner.unmappedPathPrefixes());
		assertEquals(PmsServiceModuleConfig.PARTNER_CONTROLLER_PACKAGES, partner.controllerPackages());

		ServiceModule policy = modules.policyManagerServiceModule(pathConfig, advice);
		assertEquals("/v9/policy", policy.urlPrefix());
		assertEquals(List.of("/v9/policy"), policy.unmappedPathPrefixes());
		assertEquals(List.of(PmsApiPathConfig.POLICY_PACKAGE), policy.controllerPackages());

		PmsApiPathConfig defaults = new PmsApiPathConfig(PmsApiPathConfig.DEFAULT_PARTNER_PATH_PREFIX,
				PmsApiPathConfig.DEFAULT_POLICY_PATH_PREFIX);
		assertEquals("/v1/partnermanager", defaults.getPartnerPathPrefix());
		assertEquals("/v1/policymanager", defaults.getPolicyPathPrefix());
	}
}
