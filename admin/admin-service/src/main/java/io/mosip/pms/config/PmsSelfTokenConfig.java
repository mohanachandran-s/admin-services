/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import java.security.GeneralSecurityException;
import java.util.List;

import javax.net.ssl.SSLContext;

import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactory;
import org.apache.hc.client5.http.ssl.TrustAllStrategy;
import org.apache.hc.core5.ssl.SSLContexts;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertyResolver;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import io.mosip.kernel.auth.defaultadapter.helper.TokenHelper;
import io.mosip.kernel.auth.defaultadapter.helper.TokenValidationHelper;

/**
 * {@value #PMS_SELF_TOKEN_REST_TEMPLATE}: the self-token template of PMS embedded in admin-service
 * (PMS-INTO-ADMIN batch 14, fallback C1). PMS code that standalone calls through the adapter's
 * {@code selfTokenRestTemplate} uses it when it exists, so it sends a token issued to PMS's own
 * client id, while admin keeps the adapter's template and token.
 * <p>
 * Only when the kernel auth adapter is on the classpath.
 * The template is built as the adapter's {@code BeanConfig.selfTokenRestTemplate} builds it, with
 * the settings read from the PMS environment, as standalone PMS reads them: pooled Apache client
 * ({@code mosip.kernel.http.selftoken.restTemplate.max-connection-per-route}, default 20,
 * {@code total-max-connections}, default 100), SSL bypass ({@code mosip.kernel.auth.adapter.ssl-bypass},
 * default {@code true}), cookie management off, response timeout
 * ({@code mosip.kernel.http.selftoken.restTemplate.socket-timeout}, default 0 = none), and a
 * {@link PmsSelfTokenInterceptor} as its only interceptor. It is not a default candidate, so
 * by-type {@link RestTemplate} injection in admin is unchanged.
 * <p>
 * Imported only by {@link PmsModuleImportConfig} (DESIGN section 3.2); deliberately not a scanned
 * {@code @Configuration}, so the PMS-only test context does not pick it up.
 * </p>
 */
@ConditionalOnClass(name = PmsSelfTokenConfig.ADAPTER_INTERCEPTOR)
public class PmsSelfTokenConfig {

	/** Bean name of the PMS self-token template. */
	public static final String PMS_SELF_TOKEN_REST_TEMPLATE = "pmsSelfTokenRestTemplate";

	/** The adapter class this configuration needs. */
	static final String ADAPTER_INTERCEPTOR = "io.mosip.kernel.auth.defaultadapter.config.SelfTokenRestInterceptor";

	static final String MAX_CONNECTION_PER_ROUTE = "mosip.kernel.http.selftoken.restTemplate.max-connection-per-route";

	static final String TOTAL_MAX_CONNECTIONS = "mosip.kernel.http.selftoken.restTemplate.total-max-connections";

	static final String SOCKET_TIMEOUT = "mosip.kernel.http.selftoken.restTemplate.socket-timeout";

	static final String SSL_BYPASS = "mosip.kernel.auth.adapter.ssl-bypass";

	/**
	 * @param pmsPropertyResolver   the PMS property lookups
	 * @param environment           the application environment, used when no {@code pms.} setting is present
	 * @param plainRestTemplate     the adapter's {@code plainRestTemplate}
	 * @param plainWebClient        the adapter's {@code plainWebClient}
	 * @param tokenHelper           the adapter's token helper
	 * @param tokenValidationHelper the adapter's token validation helper
	 * @return the PMS self-token template
	 * @throws GeneralSecurityException when the SSL-bypass context cannot be built
	 */
	@Bean(name = PMS_SELF_TOKEN_REST_TEMPLATE, defaultCandidate = false)
	public RestTemplate pmsSelfTokenRestTemplate(PmsPropertyResolver pmsPropertyResolver, Environment environment,
			@Qualifier("plainRestTemplate") RestTemplate plainRestTemplate,
			@Qualifier("plainWebClient") WebClient plainWebClient, TokenHelper tokenHelper,
			TokenValidationHelper tokenValidationHelper) throws GeneralSecurityException {
		Environment pmsEnvironment = pmsPropertyResolver.getPropertyResolver() instanceof Environment pms ? pms
				: environment;
		RestTemplate restTemplate = new RestTemplate(requestFactory(pmsEnvironment));
		restTemplate.setInterceptors(List.of(new PmsSelfTokenInterceptor(pmsEnvironment,
				PmsConfigEnvironmentPostProcessor.APPLICATION_NAME, plainRestTemplate, plainWebClient,
				tokenHelper, tokenValidationHelper)));
		return restTemplate;
	}

	/**
	 * The request factory of the adapter's {@code selfTokenRestTemplate}, with the settings of {@code pms}.
	 *
	 * @param pms the PMS settings
	 * @return the request factory
	 * @throws GeneralSecurityException when the SSL-bypass context cannot be built
	 */
	static HttpComponentsClientHttpRequestFactory requestFactory(PropertyResolver pms)
			throws GeneralSecurityException {
		PoolingHttpClientConnectionManagerBuilder connections = PoolingHttpClientConnectionManagerBuilder.create()
				.setMaxConnPerRoute(pms.getProperty(MAX_CONNECTION_PER_ROUTE, Integer.class, 20))
				.setMaxConnTotal(pms.getProperty(TOTAL_MAX_CONNECTIONS, Integer.class, 100));
		if (Boolean.TRUE.equals(pms.getProperty(SSL_BYPASS, Boolean.class, Boolean.TRUE))) {
			SSLContext sslContext = SSLContexts.custom().loadTrustMaterial(TrustAllStrategy.INSTANCE).build();
			connections.setSSLSocketFactory(new SSLConnectionSocketFactory(sslContext, NoopHostnameVerifier.INSTANCE));
		}
		HttpClientBuilder client = HttpClients.custom().setConnectionManager(connections.build())
				.disableCookieManagement();
		int socketTimeout = pms.getProperty(SOCKET_TIMEOUT, Integer.class, 0);
		if (socketTimeout > 0) {
			client.setDefaultRequestConfig(
					RequestConfig.custom().setResponseTimeout(Timeout.ofMilliseconds(socketTimeout)).build());
		}
		HttpComponentsClientHttpRequestFactory factory = new HttpComponentsClientHttpRequestFactory();
		factory.setHttpClient(client.build());
		return factory;
	}
}
