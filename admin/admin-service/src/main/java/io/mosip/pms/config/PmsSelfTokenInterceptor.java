/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.io.IOException;

import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.config.ConstructorArgumentValues;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.CommonAnnotationBeanPostProcessor;
import org.springframework.context.annotation.ContextAnnotationAutowireCandidateResolver;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import io.mosip.kernel.auth.defaultadapter.config.SelfTokenRenewalTaskExecutor;
import io.mosip.kernel.auth.defaultadapter.config.SelfTokenRestInterceptor;
import io.mosip.kernel.auth.defaultadapter.helper.TokenHelper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenValidationHelper;
import io.mosip.kernel.auth.defaultadapter.model.TokenHolder;

/**
 * The self token of PMS embedded in admin-service (PMS-INTO-ADMIN batch 14, fallback C1).
 * <p>
 * The kernel auth adapter builds one {@code selfTokenRestTemplate} per application, with the
 * client id, secret and app id of the first {@code spring.application.name} and one cached token,
 * so inside admin-service it would send admin's token on PMS calls. This interceptor gives PMS its
 * own token with the adapter's own classes, set up as the adapter sets them up for standalone PMS:
 * </p>
 * <ul>
 * <li>an adapter {@link SelfTokenRestInterceptor} reading
 * {@code mosip.iam.adapter.clientid|clientsecret|appid[.partner-management]} from the PMS
 * environment, fetching the token through {@code plainRestTemplate}, caching it in a token holder
 * of its own and, on a 401, validating it online and fetching a new one;</li>
 * <li>an adapter {@link SelfTokenRenewalTaskExecutor} on that holder, through {@code plainWebClient},
 * with its {@code mosip.iam.adapter.*} renewal settings read from the PMS environment.</li>
 * </ul>
 * Admin's {@code selfTokenRestTemplate}, token and renewal task are not touched.
 */
public class PmsSelfTokenInterceptor implements ClientHttpRequestInterceptor {

	private static final String RENEWAL_TASK_EXECUTOR = "pmsSelfTokenRenewTaskExecutor";

	private final TokenHolder<String> cachedToken;

	private final SelfTokenRestInterceptor delegate;

	private final SelfTokenRenewalTaskExecutor renewalTaskExecutor;

	/**
	 * @param pmsEnvironment        the PMS environment (client credentials and renewal settings)
	 * @param applicationName       the application name the adapter suffixes the credential keys with
	 * @param plainRestTemplate     the adapter's {@code plainRestTemplate}, used for the token request
	 * @param plainWebClient        the adapter's {@code plainWebClient}, used by the renewal task
	 * @param tokenHelper           the adapter's token helper
	 * @param tokenValidationHelper the adapter's token validation helper
	 */
	public PmsSelfTokenInterceptor(Environment pmsEnvironment, String applicationName, RestTemplate plainRestTemplate,
			WebClient plainWebClient, TokenHelper tokenHelper, TokenValidationHelper tokenValidationHelper) {
		this.cachedToken = new TokenHolder<>();
		this.delegate = new SelfTokenRestInterceptor(pmsEnvironment, plainRestTemplate, cachedToken, tokenHelper,
				tokenValidationHelper, applicationName);
		this.renewalTaskExecutor = createRenewalTaskExecutor(pmsEnvironment, applicationName, cachedToken,
				plainWebClient, tokenHelper);
	}

	@Override
	public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
			throws IOException {
		return delegate.intercept(request, body, execution);
	}

	/**
	 * @return the PMS token holder, shared by the interceptor and the renewal task
	 */
	public TokenHolder<String> getCachedToken() {
		return cachedToken;
	}

	/**
	 * @return the renewal task of the PMS token
	 */
	public SelfTokenRenewalTaskExecutor getRenewalTaskExecutor() {
		return renewalTaskExecutor;
	}

	/**
	 * Creates the adapter's renewal task as a bean of a private bean factory whose placeholders
	 * resolve against the PMS environment, so its {@code @Value} settings and {@code @PostConstruct}
	 * scheduling are those of standalone PMS. It is not a bean of the application context, which
	 * would resolve those settings against admin's environment.
	 *
	 * @param pmsEnvironment  the PMS environment
	 * @param applicationName the application name the adapter suffixes the credential keys with
	 * @param cachedToken     the token holder of the PMS token
	 * @param plainWebClient  the adapter's {@code plainWebClient}
	 * @param tokenHelper     the adapter's token helper
	 * @return the renewal task of the PMS token
	 */
	static SelfTokenRenewalTaskExecutor createRenewalTaskExecutor(Environment pmsEnvironment, String applicationName,
			TokenHolder<String> cachedToken, WebClient plainWebClient, TokenHelper tokenHelper) {
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		factory.setAutowireCandidateResolver(new ContextAnnotationAutowireCandidateResolver());
		factory.addEmbeddedValueResolver(pmsEnvironment::resolveRequiredPlaceholders);
		AutowiredAnnotationBeanPostProcessor values = new AutowiredAnnotationBeanPostProcessor();
		values.setBeanFactory(factory);
		factory.addBeanPostProcessor(values);
		factory.addBeanPostProcessor(new CommonAnnotationBeanPostProcessor());
		RootBeanDefinition definition = new RootBeanDefinition(SelfTokenRenewalTaskExecutor.class);
		ConstructorArgumentValues arguments = definition.getConstructorArgumentValues();
		arguments.addIndexedArgumentValue(0, cachedToken);
		arguments.addIndexedArgumentValue(1, plainWebClient);
		arguments.addIndexedArgumentValue(2, tokenHelper);
		arguments.addIndexedArgumentValue(3, pmsEnvironment);
		arguments.addIndexedArgumentValue(4, applicationName);
		factory.registerBeanDefinition(RENEWAL_TASK_EXECUTOR, definition);
		return factory.getBean(RENEWAL_TASK_EXECUTOR, SelfTokenRenewalTaskExecutor.class);
	}
}
