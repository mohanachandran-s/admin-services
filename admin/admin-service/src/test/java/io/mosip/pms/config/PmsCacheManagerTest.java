/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.junit4.SpringRunner;

import io.mosip.pms.tasklets.util.KeycloakHelper;
import io.mosip.pms.tasklets.util.TemplateHelper;
import io.mosip.pms.test.PartnerManagementServiceTest;

/**
 * PMS-INTO-ADMIN: the PMS caches use {@code pmsCacheManager}. In admin-service it is the separate manager of
 * {@link PmsCacheManagerConfig} that admin never injects or clears; in the PMS-only test context it is an alias of
 * Boot's cache manager, supplied by the test support ({@code PmsTestCompatConfig}, DESIGN section 3.5), so
 * caching there is unchanged.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = PartnerManagementServiceTest.class)
public class PmsCacheManagerTest {

	private static final String BOOT_CACHE_MANAGER = "cacheManager";

	@Autowired
	private ApplicationContext context;

	@Autowired
	private ConfigurableListableBeanFactory beanFactory;

	@Autowired
	private CacheManager unqualifiedCacheManager;

	/*
	 * Helper configurations carry no @Configuration/@Component so that the PMS
	 * test application's component scan does not pick them up.
	 */

	/** A PMS-like cached bean, as KeycloakHelper and TemplateHelper. */
	public static class PmsCachedBean {
		private final AtomicInteger calls = new AtomicInteger();

		public int calls() {
			return calls.get();
		}

		@Cacheable(value = "emailTemplates", key = "#key", cacheManager = PmsCacheManagerConfig.PMS_CACHE_MANAGER)
		public String fetch(String key) {
			return key + calls.incrementAndGet();
		}
	}

	/** Admin-service's situation: a by-type CacheManager injection point. */
	public static class AdminCacheUser {
		@Autowired
		CacheManager cacheManager;
	}

	/** A by-type injection point that tolerates no candidate. */
	public static class OptionalCacheUser {
		@Autowired(required = false)
		CacheManager cacheManager;
	}

	@EnableCaching
	static class CachingConfig {
		@Bean
		PmsCachedBean pmsCachedBean() {
			return new PmsCachedBean();
		}

		@Bean
		AdminCacheUser adminCacheUser() {
			return new AdminCacheUser();
		}
	}

	private ApplicationContextRunner runner() {
		return new ApplicationContextRunner()
				.withConfiguration(AutoConfigurations.of(CacheAutoConfiguration.class))
				.withUserConfiguration(CachingConfig.class, PmsCacheManagerConfig.class);
	}

	private static final String PMS = PmsCacheManagerConfig.PMS_CACHE_MANAGER;

	@Test
	public void pmsOnlyContextAliasesPmsCacheManagerToBootCacheManager() {
		assertTrue(Arrays.toString(beanFactory.getAliases(BOOT_CACHE_MANAGER)),
				Arrays.asList(beanFactory.getAliases(BOOT_CACHE_MANAGER)).contains(PMS));
		assertSame(context.getBean(BOOT_CACHE_MANAGER), context.getBean(PMS));
		assertSame(unqualifiedCacheManager, context.getBean(PMS));
	}

	@Test
	public void pmsCacheablePointsNamePmsCacheManagerAndKeepTheirCaches() throws NoSuchMethodException {
		Method admins = KeycloakHelper.class.getMethod("getPartnerIdsWithPartnerAdminRole");
		Cacheable adminsCache = admins.getAnnotation(Cacheable.class);
		assertEquals(PMS, adminsCache.cacheManager());
		assertArrayEquals(new String[] { "partnerAdminIdsCache" }, adminsCache.value());
		assertEquals("'partnerAdminIds'", adminsCache.key());
		assertEquals("#result.isEmpty()", adminsCache.unless());

		Method templates = TemplateHelper.class.getMethod("fetchEmailTemplate", String.class, String.class);
		Cacheable templatesCache = templates.getAnnotation(Cacheable.class);
		assertEquals(PMS, templatesCache.cacheManager());
		assertArrayEquals(new String[] { "emailTemplates" }, templatesCache.value());
		assertEquals("#langCode + '_' + #notificationType", templatesCache.key());
	}

	@Test
	public void pmsOnlyCachesLiveInTheSingleBootCacheManager() {
		assertTrue(beanFactory.containsBean(PMS));
		assertFalse(beanFactory.containsBeanDefinition(PMS));
		assertTrue(context.getBeansOfType(PmsCacheManagerConfig.class).isEmpty());
		CacheManager boot = context.getBean(BOOT_CACHE_MANAGER, CacheManager.class);
		assertTrue(boot instanceof ConcurrentMapCacheManager);
		assertSame(boot, unqualifiedCacheManager);
	}

	@Test
	public void mergedPmsCacheManagerIsSeparateAndNotInjectedByType() {
		runner().run(ctx -> {
			assertEquals(0, ctx.getBeanFactory().getAliases(BOOT_CACHE_MANAGER).length);
			CacheManager admin = ctx.getBean(BOOT_CACHE_MANAGER, CacheManager.class);
			CacheManager pmsManager = ctx.getBean(PMS, CacheManager.class);
			assertTrue(admin instanceof ConcurrentMapCacheManager);
			assertTrue(pmsManager instanceof ConcurrentMapCacheManager);
			assertNotSame(admin, pmsManager);
			assertSame(admin, ctx.getBean(AdminCacheUser.class).cacheManager);
			assertSame(admin, ctx.getBean(CacheManager.class));
			assertFalse(ctx.getBeanFactory().getBeanDefinition(PMS).isAutowireCandidate());

			PmsCachedBean pms = ctx.getBean(PmsCachedBean.class);
			assertEquals("en1", pms.fetch("en"));
			assertEquals("en1", pms.fetch("en"));
			assertEquals(1, pms.calls());
			assertNotNull(pmsManager.getCache("emailTemplates").get("en"));
			assertFalse(admin.getCacheNames().contains("emailTemplates"));

			// admin's scheduled clear walks only its own manager
			for (String name : admin.getCacheNames()) {
				admin.getCache(name).clear();
			}
			assertEquals("en1", pms.fetch("en"));
		});
	}

	@Test
	public void mergedPmsCacheManagerLeavesBootCacheManagerInPlace() {
		runner().run(ctx -> {
			assertArrayEquals(new String[] { BOOT_CACHE_MANAGER, PMS }, Arrays.stream(
					ctx.getBeanNamesForType(CacheManager.class)).sorted().toArray(String[]::new));
			assertSame(ctx.getBean(BOOT_CACHE_MANAGER), ctx.getBean(CacheManager.class));
			assertFalse(ctx.getBeanFactory().getBeanDefinition(BOOT_CACHE_MANAGER).isPrimary());
		});
	}

	@Test
	public void mergedPmsCacheManagerAloneIsNeverInjectedByType() {
		new ApplicationContextRunner().withUserConfiguration(PmsCacheManagerConfig.class)
				.withBean(OptionalCacheUser.class).run(ctx -> {
			assertTrue(ctx.getBean(PMS) instanceof ConcurrentMapCacheManager);
			assertEquals(0, ctx.getBeanFactory().getAliases(PMS).length);
			assertFalse(ctx.getBeanFactory().getBeanDefinition(PMS).isAutowireCandidate());
			assertNull(ctx.getBean(OptionalCacheUser.class).cacheManager);
		});
	}
}
