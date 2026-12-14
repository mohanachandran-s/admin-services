/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;

/**
 * The cache manager of the PMS {@code @Cacheable} methods
 * ({@code partnerAdminIdsCache}, {@code emailTemplates} and the claims lookup of
 * {@code AuthenticationContextRefUtil}), which name it with
 * {@code cacheManager = "pmsCacheManager"}.
 * <p>
 * In admin-service {@code pmsCacheManager} is a separate
 * {@link ConcurrentMapCacheManager} (the type Boot configures by default). It is
 * not an autowire candidate, so admin's {@code cacheManager} stays the only one
 * injected by type, Boot's cache auto-configuration does not back off, and
 * admin's scheduled cache clearing never reaches the PMS caches.
 * </p>
 * <p>
 * Imported only by {@link PmsModuleImportConfig} (DESIGN section 3.2); deliberately not a scanned
 * {@code @Configuration}, so the PMS-only test context does not pick it up.
 * </p>
 */
public class PmsCacheManagerConfig {

	/** Bean name named by the PMS {@code @Cacheable} methods. */
	public static final String PMS_CACHE_MANAGER = "pmsCacheManager";

	/**
	 * The PMS cache manager inside admin-service.
	 *
	 * @return a dynamic concurrent-map cache manager, as Boot's default one
	 */
	@Bean(name = PMS_CACHE_MANAGER, autowireCandidate = false, defaultCandidate = false)
	public CacheManager pmsCacheManager() {
		return new ConcurrentMapCacheManager();
	}
}
