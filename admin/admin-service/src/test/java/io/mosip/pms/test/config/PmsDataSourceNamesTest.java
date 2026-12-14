/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.test.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaDialect;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.JpaVendorAdapter;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.stereotype.Repository;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.transaction.PlatformTransactionManager;

import io.mosip.pms.common.helper.FilterHelper;
import io.mosip.pms.common.helper.SearchHelper;
import io.mosip.pms.common.repository.UserDetailsRepository;
import io.mosip.pms.config.PartnerManagerDataSourceConfig;
import io.mosip.pms.device.authdevice.repository.RegistrationDeviceSubTypeRepository;
import io.mosip.pms.device.authdevice.repository.RegistrationDeviceTypeRepository;
import io.mosip.pms.test.PartnerManagementServiceTest;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;

/**
 * PMS-INTO-ADMIN batch 4 (bean_clash, AC-1/4/8): the PMS JPA beans carry
 * {@code pms*} names, the persistence unit is {@code pms}, the pms-common
 * helpers bind to that unit, and the three repositories whose default names
 * collide with admin-service beans are registered as {@code pms<Name>}. The
 * standalone context still resolves every one of them by type.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = PartnerManagementServiceTest.class)
public class PmsDataSourceNamesTest {

	@Autowired
	private ApplicationContext applicationContext;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Test
	public void jpaBeansHavePmsNamesOnly() {
		assertSame(applicationContext.getBean("pmsDataSource"), applicationContext.getBean(DataSource.class));
		assertTrue(applicationContext.getBean("&pmsEntityManagerFactory") instanceof LocalContainerEntityManagerFactoryBean);
		assertSame(transactionManager, applicationContext.getBean("pmsTransactionManager"));
		assertTrue(applicationContext.getBean("pmsJpaVendorAdapter") instanceof JpaVendorAdapter);
		assertTrue(applicationContext.getBean("pmsJpaDialect") instanceof JpaDialect);
		for (String oldName : new String[] { "dataSource", "entityManagerFactory", "transactionManager",
				"jpaVendorAdapter", "jpaDialect" }) {
			assertFalse("old JPA bean name still registered: " + oldName, applicationContext.containsBean(oldName));
		}
	}

	@Test
	public void persistenceUnitIsPms() {
		assertEquals("pms", PartnerManagerDataSourceConfig.PERSISTENCE_UNIT);
		LocalContainerEntityManagerFactoryBean factoryBean = applicationContext
				.getBean("&pmsEntityManagerFactory", LocalContainerEntityManagerFactoryBean.class);
		assertEquals("pms", factoryBean.getPersistenceUnitName());
		assertTrue(transactionManager instanceof JpaTransactionManager);
		assertSame(entityManagerFactory, ((JpaTransactionManager) transactionManager).getEntityManagerFactory());
	}

	@Test
	public void repositoriesUsePmsFactoryAndTransactionManager() {
		EnableJpaRepositories jpa = PartnerManagerDataSourceConfig.class.getAnnotation(EnableJpaRepositories.class);
		assertEquals("pmsEntityManagerFactory", jpa.entityManagerFactoryRef());
		assertEquals("pmsTransactionManager", jpa.transactionManagerRef());
	}

	@Test
	public void helpersBindToPmsPersistenceUnit() throws NoSuchFieldException {
		assertEquals("pms", unitName(FilterHelper.class));
		assertEquals("pms", unitName(SearchHelper.class));
	}

	@Test
	public void collidingRepositoriesHavePmsNames() {
		Map<String, Class<?>> renamed = Map.of(
				"pmsRegistrationDeviceSubTypeRepository", RegistrationDeviceSubTypeRepository.class,
				"pmsRegistrationDeviceTypeRepository", RegistrationDeviceTypeRepository.class,
				"pmsUserDetailsRepository", UserDetailsRepository.class);
		for (Map.Entry<String, Class<?>> entry : renamed.entrySet()) {
			assertEquals(entry.getKey(), entry.getValue().getAnnotation(Repository.class).value());
			assertSame(applicationContext.getBean(entry.getValue()), applicationContext.getBean(entry.getKey()));
		}
		for (String oldName : new String[] { "registrationDeviceSubTypeRepository",
				"registrationDeviceTypeRepository", "userDetailsRepository" }) {
			assertFalse("colliding repository name still registered: " + oldName,
					applicationContext.containsBean(oldName));
		}
	}

	private static String unitName(Class<?> helper) throws NoSuchFieldException {
		Field field = helper.getDeclaredField("entityManager");
		return field.getAnnotation(PersistenceContext.class).unitName();
	}
}
