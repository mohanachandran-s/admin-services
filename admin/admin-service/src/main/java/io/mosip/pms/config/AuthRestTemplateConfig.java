/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.config;

import io.mosip.pms.common.util.Jackson2RestTemplateSupport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestTemplate;

import io.mosip.pms.partner.dto.AccessTokenResponse;
import io.mosip.pms.partner.keycloak.service.MemoryCache;

@Configuration
@EnableScheduling
@EnableAsync
public class AuthRestTemplateConfig {

	/** Name of the PMS RestTemplate bean. */
	public static final String AUTH_REST_TEMPLATE = "authRestTemplate";

	/*
	 * Not annotated @Primary: inside admin-service it must not capture by-type
	 * RestTemplate injection points of admin (PMS-INTO-ADMIN, DESIGN 2).
	 */
	@Bean(name = AUTH_REST_TEMPLATE)
	public RestTemplate restTemplate() {
		return Jackson2RestTemplateSupport.useJackson2(new RestTemplate());
	}
	
	@Bean
	public MemoryCache<String, AccessTokenResponse> memoryCache() {
		return new MemoryCache<>(1);
	}

}
