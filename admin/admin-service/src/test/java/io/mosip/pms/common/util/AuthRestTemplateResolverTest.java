package io.mosip.pms.common.util;

import static org.junit.Assert.assertSame;

import org.junit.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.web.client.RestTemplate;

public class AuthRestTemplateResolverTest {

	private static RestTemplate register(DefaultListableBeanFactory bf, String name, boolean primary) {
		RestTemplate template = new RestTemplate();
		RootBeanDefinition definition = new RootBeanDefinition(RestTemplate.class, () -> template);
		definition.setPrimary(primary);
		bf.registerBeanDefinition(name, definition);
		return template;
	}

	private static RestTemplate resolve(DefaultListableBeanFactory bf) {
		return AuthRestTemplateResolver.resolve(bf, bf.getBeanProvider(RestTemplate.class));
	}

	@Test
	public void namedAuthRestTemplateWinsOverAnotherPrimary() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		register(bf, "restTemplate", true);
		RestTemplate auth = register(bf, AuthRestTemplateResolver.AUTH_REST_TEMPLATE, false);
		assertSame(auth, resolve(bf));
	}

	@Test
	public void namedAuthRestTemplateUsedWhenItIsPrimary() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		RestTemplate auth = register(bf, AuthRestTemplateResolver.AUTH_REST_TEMPLATE, true);
		register(bf, "selfTokenRestTemplate", false);
		assertSame(auth, resolve(bf));
	}

	@Test
	public void absentNameFallsBackToPrimaryByType() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		register(bf, "other", false);
		RestTemplate primary = register(bf, "restTemplate", true);
		assertSame(primary, resolve(bf));
	}

	@Test
	public void absentNameFallsBackToSingleByType() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		RestTemplate only = register(bf, "selfTokenRestTemplate", false);
		assertSame(only, resolve(bf));
	}

	@Test
	public void nonRestTemplateBeanNamedAuthRestTemplateIsIgnored() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		bf.registerSingleton(AuthRestTemplateResolver.AUTH_REST_TEMPLATE, "not a template");
		RestTemplate only = register(bf, "restTemplate", false);
		assertSame(only, resolve(bf));
	}

	@Test(expected = NoSuchBeanDefinitionException.class)
	public void noRestTemplateFailsLikeUnqualifiedInjection() {
		resolve(new DefaultListableBeanFactory());
	}

	@Test(expected = NoUniqueBeanDefinitionException.class)
	public void ambiguousRestTemplatesWithoutPrimaryFailLikeUnqualifiedInjection() {
		DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
		register(bf, "a", false);
		register(bf, "b", false);
		resolve(bf);
	}
}
