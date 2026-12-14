/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.common.service;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.web.client.RestTemplate;

import io.mosip.pms.common.util.AuthRestTemplateResolver;

/**
 * Which RestTemplate {@link NotificatonService#setRestTemplate} injects: the named PMS
 * {@code authRestTemplate} when present, else the unique or primary RestTemplate.
 */
public class NotificatonServiceRestTemplateTest {

	private static RestTemplate register(DefaultListableBeanFactory bf, String name, boolean primary) {
		RestTemplate template = new RestTemplate();
		RootBeanDefinition definition = new RootBeanDefinition(RestTemplate.class, () -> template);
		definition.setPrimary(primary);
		bf.registerBeanDefinition(name, definition);
		return template;
	}

	private static NotificatonService inject(DefaultListableBeanFactory bf) {
		NotificatonService service = new NotificatonService();
		assertNull(service.restTemplate);
		service.setRestTemplate(bf, bf.getBeanProvider(RestTemplate.class));
		return service;
	}

	@Test
	public void namedAuthRestTemplateIsInjectedEvenWhenAnotherIsPrimary() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		register(bf, "restTemplate", true);
		RestTemplate auth = register(bf, AuthRestTemplateResolver.AUTH_REST_TEMPLATE, false);
		assertSame(auth, inject(bf).restTemplate);
	}

	@Test
	public void absentNamedBeanFallsBackToPrimaryRestTemplate() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		register(bf, "selfTokenRestTemplate", false);
		RestTemplate primary = register(bf, "restTemplate", true);
		assertSame(primary, inject(bf).restTemplate);
	}

	@Test(expected = NoSuchBeanDefinitionException.class)
	public void noRestTemplateFailsLikeAnUnqualifiedInjection() {
		inject(new DefaultListableBeanFactory());
	}
}
