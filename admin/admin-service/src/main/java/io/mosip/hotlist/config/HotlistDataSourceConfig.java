package io.mosip.hotlist.config;

import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.hibernate.SpringImplicitNamingStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import jakarta.persistence.EntityManagerFactory;

/**
 * The {@code mosip_hotlist} JPA stack of the embedded hotlist module (DESIGN section 3, ADR-HTL-2): its own
 * datasource, entity manager factory (persistence unit {@value #PERSISTENCE_UNIT}) and transaction manager, next to
 * admin's {@code master*} and PMS's {@code pms*} ones. The beans carry explicit {@code hotlist*} names and none is
 * {@code @Primary}, so by-type injection elsewhere keeps getting the {@code master*} beans.
 * <p>
 * Standalone hotlist-service got its datasource from Spring Boot ({@code spring.datasource.*} mapped from
 * {@code mosip.hotlist.datasource.*}) and its entity manager factory from {@code HotlistConfig}; this class
 * replaces both. The JPA settings are those of {@code HotlistConfig}: Spring's implicit naming strategy and the
 * camel-case-to-underscores physical naming strategy (the entities map {@code idHash} to {@code id_hash}). The
 * Hibernate interceptor is deliberately not registered, as before (KL-HOTLIST-001). The repositories keep Spring
 * Data's default base class, as standalone.
 * <p>
 * The dialect is optional (C4): when {@code mosip.hotlist.datasource.dialect} is blank, no {@code hibernate.dialect}
 * is set and Hibernate detects it from the connection.
 * <p>
 * Imported only by {@link HotlistModuleImportConfig}, so it follows that switch.
 */
@Configuration(proxyBeanMethods = false)
@EnableTransactionManagement
@EnableJpaRepositories(basePackages = HotlistDataSourceConfig.REPOSITORY_PACKAGE, entityManagerFactoryRef = HotlistDataSourceConfig.ENTITY_MANAGER_FACTORY, transactionManagerRef = HotlistDataSourceConfig.TRANSACTION_MANAGER)
public class HotlistDataSourceConfig {

	/** JPA persistence unit of the hotlist entity manager factory. */
	public static final String PERSISTENCE_UNIT = "hotlist";

	/** Bean name of the hotlist entity manager factory. */
	public static final String ENTITY_MANAGER_FACTORY = "hotlistEntityManagerFactory";

	/** Bean name of the hotlist transaction manager, named by every hotlist {@code @Transactional}. */
	public static final String TRANSACTION_MANAGER = "hotlistTransactionManager";

	static final String REPOSITORY_PACKAGE = "io.mosip.hotlist.repository";

	static final String ENTITY_PACKAGE = "io.mosip.hotlist.entity";

	static final String DIALECT = "hibernate.dialect";

	static final String USE_JDBC_METADATA_DEFAULTS = "hibernate.temp.use_jdbc_metadata_defaults";

	@Bean
	public DataSource hotlistDataSource(@Value("${mosip.hotlist.datasource.driverClassName}") String driverClassName,
			@Value("${mosip.hotlist.datasource.url}") String url,
			@Value("${mosip.hotlist.datasource.username}") String username,
			@Value("${mosip.hotlist.datasource.password}") String password,
			@Value("${hikari.maximumPoolSize:25}") int maximumPoolSize,
			@Value("${hikari.validationTimeout:3000}") long validationTimeout,
			@Value("${hikari.connectionTimeout:60000}") long connectionTimeout,
			@Value("${hikari.idleTimeout:200000}") long idleTimeout,
			@Value("${hikari.minimumIdle:0}") int minimumIdle) {
		HikariConfig config = new HikariConfig();
		config.setPoolName("hotlist");
		config.setDriverClassName(driverClassName);
		config.setJdbcUrl(url);
		config.setUsername(username);
		config.setPassword(password);
		config.setMaximumPoolSize(maximumPoolSize);
		config.setValidationTimeout(validationTimeout);
		config.setConnectionTimeout(connectionTimeout);
		config.setIdleTimeout(idleTimeout);
		config.setMinimumIdle(minimumIdle);
		return new HikariDataSource(config);
	}

	@Bean
	public LocalContainerEntityManagerFactoryBean hotlistEntityManagerFactory(
			@Qualifier("hotlistDataSource") DataSource hotlistDataSource,
			@Value("${mosip.hotlist.datasource.dialect:}") String dialect) {
		LocalContainerEntityManagerFactoryBean entityManagerFactory = new LocalContainerEntityManagerFactoryBean();
		entityManagerFactory.setDataSource(hotlistDataSource);
		entityManagerFactory.setPackagesToScan(ENTITY_PACKAGE);
		entityManagerFactory.setPersistenceUnitName(PERSISTENCE_UNIT);
		entityManagerFactory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
		entityManagerFactory.setJpaPropertyMap(jpaProperties(dialect));
		return entityManagerFactory;
	}

	@Bean
	public PlatformTransactionManager hotlistTransactionManager(
			@Qualifier(ENTITY_MANAGER_FACTORY) EntityManagerFactory entityManagerFactory) {
		return new JpaTransactionManager(entityManagerFactory);
	}

	/**
	 * The JPA properties of {@code HotlistConfig}, without the interceptor (KL-HOTLIST-001). With an explicit
	 * dialect Hibernate is told, as before, not to read the JDBC metadata at boot; with a blank one both settings
	 * are left out so that Hibernate detects the dialect from the connection.
	 *
	 * @param dialect the configured dialect, blank when not configured
	 * @return the properties of the hotlist entity manager factory
	 */
	@SuppressWarnings("removal")
	static Map<String, Object> jpaProperties(String dialect) {
		Map<String, Object> jpaProperties = new HashMap<>();
		if (dialect != null && !dialect.isBlank()) {
			jpaProperties.put(DIALECT, dialect.trim());
			jpaProperties.put(USE_JDBC_METADATA_DEFAULTS, Boolean.FALSE);
		}
		jpaProperties.put("hibernate.implicit_naming_strategy", SpringImplicitNamingStrategy.class.getName());
		jpaProperties.put("hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class.getName());
		return jpaProperties;
	}
}
