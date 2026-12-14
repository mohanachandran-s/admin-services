/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.config;

import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaDialect;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.JpaVendorAdapter;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import io.mosip.kernel.dataaccess.hibernate.repository.impl.HibernateRepositoryImpl;
import jakarta.persistence.EntityManagerFactory;

/**
 * PMS-owned JPA configuration. It replaces the kernel HibernateDaoConfig base
 * class, whose entity scan and repository scan cover every io.mosip package
 * and would register kernel entities and repositories that clash with the PMS
 * ones (MOSIP-45835, DESIGN 1, Q2). Settings are the same as the kernel class.
 *
 * The beans carry explicit {@code pms*} names and the persistence unit is
 * {@code pms}, so the PMS JPA stack can sit next to the admin {@code master*}
 * one in the consolidated admin-service without a bean-name clash (PMS-INTO-ADMIN
 * bean_clash). Standalone PMS has only these beans, so by-type injection is
 * unchanged.
 *
 * @author Kamesh Shekhar Prasad
 */
@Configuration
@ConditionalOnProperty(name = "javax.persistence.jdbc.url")
@EnableTransactionManagement
@EnableJpaRepositories(entityManagerFactoryRef = "pmsEntityManagerFactory", transactionManagerRef = "pmsTransactionManager", basePackages = "io.mosip.pms", repositoryBaseClass = HibernateRepositoryImpl.class)
public class PartnerManagerDataSourceConfig {

	private static final Logger LOGGER = LoggerFactory.getLogger(PartnerManagerDataSourceConfig.class);

	/** JPA persistence unit of the PMS entity manager factory. */
	public static final String PERSISTENCE_UNIT = "pms";

	private static final String INTERCEPTOR_KEY = "hibernate.ejb.interceptor";

	@Autowired
	private Environment environment;

	@Autowired
	private ObjectProvider<PmsPropertyResolver> pmsPropertyResolver;

	private PmsPropertyResolver properties;

	@Bean
	public DataSource pmsDataSource() {
		PmsPropertyResolver resolver = properties();
		HikariConfig config = new HikariConfig();
		config.setDriverClassName(resolver.getProperty("javax.persistence.jdbc.driver"));
		config.setJdbcUrl(resolver.getProperty("javax.persistence.jdbc.url"));
		config.setUsername(resolver.getProperty("javax.persistence.jdbc.user"));
		config.setPassword(resolver.getProperty("javax.persistence.jdbc.password"));
		if (resolver.containsProperty("javax.persistence.jdbc.schema")) {
			config.setSchema(resolver.getProperty("javax.persistence.jdbc.schema"));
		}
		config.setMaximumPoolSize(resolver.getProperty("hikari.maximumPoolSize", Integer.class, 25));
		config.setValidationTimeout(resolver.getProperty("hikari.validationTimeout", Long.class, 3000L));
		config.setConnectionTimeout(resolver.getProperty("hikari.connectionTimeout", Long.class, 60000L));
		config.setIdleTimeout(resolver.getProperty("hikari.idleTimeout", Long.class, 200000L));
		config.setMinimumIdle(resolver.getProperty("hikari.minimumIdle", Integer.class, 0));
		return new HikariDataSource(config);
	}

	@Bean
	public LocalContainerEntityManagerFactoryBean pmsEntityManagerFactory() {
		LocalContainerEntityManagerFactoryBean entityManagerFactory = new LocalContainerEntityManagerFactoryBean();
		entityManagerFactory.setDataSource(pmsDataSource());
		entityManagerFactory.setPackagesToScan("io.mosip.pms");
		entityManagerFactory.setPersistenceUnitName(PERSISTENCE_UNIT);
		entityManagerFactory.setJpaPropertyMap(jpaProperties());
		entityManagerFactory.setJpaVendorAdapter(pmsJpaVendorAdapter());
		entityManagerFactory.setJpaDialect(pmsJpaDialect());
		return entityManagerFactory;
	}

	@Bean
	public JpaVendorAdapter pmsJpaVendorAdapter() {
		HibernateJpaVendorAdapter vendorAdapter = new HibernateJpaVendorAdapter();
		vendorAdapter.setGenerateDdl(true);
		vendorAdapter.setShowSql(true);
		return vendorAdapter;
	}

	@Bean
	public JpaDialect pmsJpaDialect() {
		return new HibernateJpaDialect();
	}

	@Bean
	public PlatformTransactionManager pmsTransactionManager(
			@Qualifier("pmsEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
		JpaTransactionManager transactionManager = new JpaTransactionManager(entityManagerFactory);
		transactionManager.setDataSource(pmsDataSource());
		transactionManager.setJpaDialect(pmsJpaDialect());
		return transactionManager;
	}

	private Map<String, Object> jpaProperties() {
		HashMap<String, Object> jpaProperties = new HashMap<>();
		put(jpaProperties, "hibernate.hbm2ddl.auto", "update");
		put(jpaProperties, "hibernate.dialect", "org.hibernate.dialect.MySQL5Dialect");
		put(jpaProperties, "hibernate.show_sql", "true");
		put(jpaProperties, "hibernate.format_sql", "true");
		put(jpaProperties, "hibernate.connection.charSet", "utf8");
		put(jpaProperties, "hibernate.cache.use_second_level_cache", "false");
		put(jpaProperties, "hibernate.cache.use_query_cache", "false");
		put(jpaProperties, "hibernate.cache.use_structured_entries", "false");
		put(jpaProperties, "hibernate.generate_statistics", "false");
		put(jpaProperties, "hibernate.jdbc.lob.non_contextual_creation", "false");
		put(jpaProperties, "hibernate.current_session_context_class", "jta");
		put(jpaProperties, INTERCEPTOR_KEY, "hibernate.empty.interceptor");
		return jpaProperties;
	}

	/**
	 * The resolver of the PMS datasource keys: the PMS view ({@link PmsCodeEnvironment})
	 * when a {@code pms.} setting is present, the application Environment otherwise.
	 */
	private PmsPropertyResolver properties() {
		if (properties == null) {
			properties = pmsPropertyResolver.getIfAvailable(() -> new PmsPropertyResolver(environment));
		}
		return properties;
	}

	private void put(Map<String, Object> jpaProperties, String key, String defaultValue) {
		PmsPropertyResolver resolver = properties();
		if (INTERCEPTOR_KEY.equals(key)) {
			if (resolver.containsProperty(key)) {
				try {
					jpaProperties.put(key, BeanUtils.instantiateClass(Class.forName(resolver.getProperty(key))));
				} catch (ClassNotFoundException | org.springframework.beans.BeanInstantiationException e) {
					LOGGER.error("Error while configuring Interceptor.", e);
				}
			}
		} else {
			jpaProperties.put(key, resolver.containsProperty(key) ? resolver.getProperty(key) : defaultValue);
		}
	}
}
