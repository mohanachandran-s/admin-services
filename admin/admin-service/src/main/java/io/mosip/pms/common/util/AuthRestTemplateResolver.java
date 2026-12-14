package io.mosip.pms.common.util;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.client.RestTemplate;

/**
 * Resolves the RestTemplate used by pms-common beans: the PMS {@code authRestTemplate} when the
 * context defines it (standalone PMS, and PMS embedded in admin-service), otherwise the same
 * unique-or-primary RestTemplate an unqualified by-type injection would receive.
 */
public final class AuthRestTemplateResolver {

	/** Bean name of the PMS auth RestTemplate. */
	public static final String AUTH_REST_TEMPLATE = "authRestTemplate";

	private AuthRestTemplateResolver() {
	}

	/**
	 * @param beanFactory the owning bean factory
	 * @param byType      provider of RestTemplate beans by type
	 * @return the {@code authRestTemplate} bean if present, else the by-type RestTemplate
	 * @throws org.springframework.beans.BeansException if neither resolves, as an unqualified injection would
	 */
	public static RestTemplate resolve(BeanFactory beanFactory, ObjectProvider<RestTemplate> byType) {
		if (beanFactory.containsBean(AUTH_REST_TEMPLATE)
				&& beanFactory.isTypeMatch(AUTH_REST_TEMPLATE, RestTemplate.class)) {
			return beanFactory.getBean(AUTH_REST_TEMPLATE, RestTemplate.class);
		}
		return byType.getObject();
	}
}
