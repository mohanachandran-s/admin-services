/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestTemplate;

/**
 * PMS-INTO-ADMIN: {@code authRestTemplate} ({@link AuthRestTemplateConfig#AUTH_REST_TEMPLATE}) is a plain
 * candidate, never primary. PMS no longer runs standalone (DESIGN section 3.1), so the standalone
 * {@code PmsStandalonePrimaryBfpp} and its cases are retired (decision oq8_retire_standalone_tests); every PMS
 * injection point names the bean, and admin's by-type {@code RestTemplate} injection is not captured.
 * Merged cover: {@code FullApplicationContextWithPmsTest#adminPrimaryBeansAreUnchanged}.
 */
public class PmsStandalonePrimaryBfppTest {

	/*
	 * The helper configurations below carry no @Configuration: this package is
	 * component-scanned by the PMS test application, and they are registered
	 * explicitly (lite mode) only in the runners of this class.
	 */

	/** Another RestTemplate, as found in the PMS and admin contexts. */
	static class OtherRestTemplateConfig {
		@Bean
		RestTemplate restTemplate() {
			return new RestTemplate();
		}
	}

	/** Admin-service's situation: its own primary RestTemplate. */
	static class HostPrimaryRestTemplateConfig {
		@Bean
		@Primary
		RestTemplate hostRestTemplate() {
			return new RestTemplate();
		}
	}

	/** AuthRestTemplateConfig as it was at the base: {@code @Primary} on the bean method. */
	static class BaseAuthRestTemplateConfig {
		@Primary
		@Bean(name = "authRestTemplate")
		RestTemplate restTemplate() {
			return new RestTemplate();
		}
	}

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(AuthRestTemplateConfig.class, OtherRestTemplateConfig.class);

	@Test
	public void authRestTemplateIsNotPrimaryAndByTypeIsAmbiguous() {
		runner.run(context -> {
			assertFalse(context.getBeanFactory().getBeanDefinition(AuthRestTemplateConfig.AUTH_REST_TEMPLATE)
					.isPrimary());
			try {
				context.getBean(RestTemplate.class);
				throw new AssertionError("expected two RestTemplate candidates and no primary");
			} catch (NoUniqueBeanDefinitionException expected) {
				assertEquals(2, expected.getNumberOfBeansFound());
			}
		});
	}

	@Test
	public void hostPrimaryRestTemplateWinsByType() {
		runner.withUserConfiguration(HostPrimaryRestTemplateConfig.class).run(context -> {
			assertFalse(context.getBeanFactory().getBeanDefinition(AuthRestTemplateConfig.AUTH_REST_TEMPLATE)
					.isPrimary());
			assertSame(context.getBean("hostRestTemplate"), context.getBean(RestTemplate.class));
		});
	}

	@Test
	public void authRestTemplateDiffersFromBaseOnlyAtPrimary() {
		new ApplicationContextRunner().withUserConfiguration(BaseAuthRestTemplateConfig.class,
				OtherRestTemplateConfig.class).run(base -> runner.run(branch -> {
					assertTrue(base.getBeanFactory().getBeanDefinition("authRestTemplate").isPrimary());
					assertFalse(branch.getBeanFactory().getBeanDefinition(AuthRestTemplateConfig.AUTH_REST_TEMPLATE)
							.isPrimary());
					assertSame(base.getBean("authRestTemplate"), base.getBean(RestTemplate.class));
					assertEquals("authRestTemplate", AuthRestTemplateConfig.AUTH_REST_TEMPLATE);
					assertTrue(branch.getBean(AuthRestTemplateConfig.AUTH_REST_TEMPLATE) instanceof RestTemplate);
				}));
	}
}
