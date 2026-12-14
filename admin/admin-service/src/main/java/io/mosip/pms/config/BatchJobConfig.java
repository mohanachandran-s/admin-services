/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/* 
 * Copyright
 * 
 */
package io.mosip.pms.config;

import java.nio.charset.StandardCharsets;
import java.sql.Types;

import javax.sql.DataSource;

import org.springframework.batch.core.configuration.BatchConfigurationException;
import org.springframework.batch.core.configuration.DuplicateJobException;
import org.springframework.batch.core.configuration.JobRegistry;
import org.springframework.batch.core.configuration.support.MapJobRegistry;
import org.springframework.batch.core.converter.DateToStringConverter;
import org.springframework.batch.core.converter.DefaultJobParametersConverter;
import org.springframework.batch.core.converter.JobParametersConverter;
import org.springframework.batch.core.converter.LocalDateTimeToStringConverter;
import org.springframework.batch.core.converter.LocalDateToStringConverter;
import org.springframework.batch.core.converter.LocalTimeToStringConverter;
import org.springframework.batch.core.converter.StringToDateConverter;
import org.springframework.batch.core.converter.StringToLocalDateConverter;
import org.springframework.batch.core.converter.StringToLocalDateTimeConverter;
import org.springframework.batch.core.converter.StringToLocalTimeConverter;
import org.springframework.batch.core.job.DefaultJobKeyGenerator;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.launch.support.JobOperatorFactoryBean;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.RunIdIncrementer;
import org.springframework.batch.core.repository.ExecutionContextSerializer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.dao.DefaultExecutionContextSerializer;
import org.springframework.batch.core.repository.support.JdbcJobRepositoryFactoryBean;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.database.support.DefaultDataFieldMaxValueIncrementerFactory;
import org.springframework.batch.infrastructure.support.DatabaseType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.batch.autoconfigure.BatchConversionServiceCustomizer;
import org.springframework.boot.batch.jdbc.autoconfigure.BatchJdbcProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;

import io.micrometer.observation.ObservationRegistry;
import io.mosip.pms.tasklets.ApiKeyExpiryTasklet;
import io.mosip.pms.tasklets.DeletePastNotificationsTasklet;
import io.mosip.pms.tasklets.FTMChipCertificateExpiryTasklet;
import io.mosip.pms.tasklets.MispLicenseExpiryTasklet;
import io.mosip.pms.tasklets.PartnerCertificateExpiryTasklet;
import io.mosip.pms.tasklets.RootAndIntermediateCertificateExpiryTasklet;
import io.mosip.pms.tasklets.SbiExpiryTasklet;
import io.mosip.pms.tasklets.WeeklyNotificationsTasklet;
import io.mosip.pms.tasklets.SbiExpiryAutoDeactivationTasklet;
import io.mosip.pms.tasklets.ApiKeyExpiryAutoDeactivationTasklet;
import io.mosip.pms.tasklets.MispLicenseExpiryAutoDeactivationTasklet;

/**
 * PMS batch jobs. The Steps and Jobs run on PMS-named batch infrastructure:
 * {@code pmsJobRepository} on {@code pmsDataSource}/{@code pmsTransactionManager}
 * and {@code pmsJobLauncher}. Both are built exactly as the Spring Boot batch
 * auto-configuration builds its {@code jobRepository} and {@code jobOperator}
 * (same {@code spring.batch.jdbc.*} properties, default {@code BATCH_} table
 * prefix), so standalone PMS keeps the same job metadata tables and behaviour.
 * They are not default autowire candidates, so a host application (admin-service)
 * that injects {@code JobRepository}/{@code JobLauncher} by type keeps its own
 * (PMS-INTO-ADMIN batch 6).
 */
@Configuration
public class BatchJobConfig {

	/** Bean name of the PMS job repository. */
	public static final String PMS_JOB_REPOSITORY = "pmsJobRepository";

	/** Bean name of the PMS job launcher. */
	public static final String PMS_JOB_LAUNCHER = "pmsJobLauncher";

	private static final String PMS_DATA_SOURCE = "pmsDataSource";

	private static final String PMS_TRANSACTION_MANAGER = "pmsTransactionManager";

	/** Same defaults as Spring Batch JdbcDefaultBatchConfiguration. */
	private static final String DEFAULT_TABLE_PREFIX = "BATCH_";

	private static final int DEFAULT_MAX_VARCHAR_LENGTH = 2500;

	@Bean(name = PMS_JOB_REPOSITORY, defaultCandidate = false)
	public JobRepository pmsJobRepository(@Qualifier(PMS_DATA_SOURCE) DataSource dataSource,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager,
			ObjectProvider<BatchJdbcProperties> batchJdbcProperties,
			ObjectProvider<BatchConversionServiceCustomizer> conversionServiceCustomizers,
			ObjectProvider<ExecutionContextSerializer> executionContextSerializer) {
		BatchJdbcProperties properties = batchJdbcProperties.getIfAvailable(BatchJdbcProperties::new);
		DefaultConversionService conversionService = batchConversionService();
		conversionServiceCustomizers.orderedStream().forEach(customizer -> customizer.customize(conversionService));
		JdbcJobRepositoryFactoryBean factory = new JdbcJobRepositoryFactoryBean();
		try {
			factory.setDataSource(dataSource);
			factory.setTransactionManager(transactionManager);
			factory.setDatabaseType(DatabaseType.fromMetaData(dataSource).name());
			factory.setIncrementerFactory(new DefaultDataFieldMaxValueIncrementerFactory(dataSource));
			factory.setJobKeyGenerator(new DefaultJobKeyGenerator());
			factory.setClobType(Types.CLOB);
			factory.setTablePrefix(properties.getTablePrefix() != null ? properties.getTablePrefix()
					: DEFAULT_TABLE_PREFIX);
			factory.setJobInstanceIncrementerName("JOB_INSTANCE_SEQ");
			factory.setJobExecutionIncrementerName("JOB_EXECUTION_SEQ");
			factory.setStepExecutionIncrementerName("STEP_EXECUTION_SEQ");
			factory.setSerializer(executionContextSerializer.getIfAvailable(DefaultExecutionContextSerializer::new));
			factory.setConversionService(conversionService);
			factory.setJdbcOperations(new JdbcTemplate(dataSource));
			factory.setCharset(StandardCharsets.UTF_8);
			factory.setMaxVarCharLength(DEFAULT_MAX_VARCHAR_LENGTH);
			factory.setIsolationLevelForCreateEnum(properties.getIsolationLevelForCreate() != null
					? properties.getIsolationLevelForCreate()
					: Isolation.SERIALIZABLE);
			factory.setValidateTransactionState(properties.isValidateTransactionState());
			factory.afterPropertiesSet();
			return factory.getObject();
		} catch (Exception e) {
			throw new BatchConfigurationException("Unable to configure the PMS job repository", e);
		}
	}

	@Bean(name = PMS_JOB_LAUNCHER, defaultCandidate = false)
	public JobOperator pmsJobLauncher(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager,
			ObjectProvider<JobRegistry> jobRegistry, ObjectProvider<JobParametersConverter> jobParametersConverter,
			ApplicationContext applicationContext) {
		JobOperatorFactoryBean factory = new JobOperatorFactoryBean();
		try {
			factory.setJobRepository(jobRepository);
			factory.setJobRegistry(jobRegistry.getIfAvailable(() -> jobRegistryOf(applicationContext)));
			factory.setTransactionManager(transactionManager);
			factory.setObservationRegistry(ObservationRegistry.NOOP);
			factory.setJobParametersConverter(jobParametersConverter.getIfAvailable(DefaultJobParametersConverter::new));
			factory.setTaskExecutor(new SyncTaskExecutor());
			factory.afterPropertiesSet();
			return factory.getObject();
		} catch (Exception e) {
			throw new BatchConfigurationException("Unable to configure the PMS job launcher", e);
		}
	}

	private static JobRegistry jobRegistryOf(ApplicationContext applicationContext) {
		MapJobRegistry registry = new MapJobRegistry();
		for (Job job : applicationContext.getBeansOfType(Job.class).values()) {
			try {
				registry.register(job);
			} catch (DuplicateJobException e) {
				throw new BatchConfigurationException(e);
			}
		}
		return registry;
	}

	private static DefaultConversionService batchConversionService() {
		DefaultConversionService conversionService = new DefaultConversionService();
		conversionService.addConverter(new DateToStringConverter());
		conversionService.addConverter(new StringToDateConverter());
		conversionService.addConverter(new LocalDateToStringConverter());
		conversionService.addConverter(new StringToLocalDateConverter());
		conversionService.addConverter(new LocalTimeToStringConverter());
		conversionService.addConverter(new StringToLocalTimeConverter());
		conversionService.addConverter(new LocalDateTimeToStringConverter());
		conversionService.addConverter(new StringToLocalDateTimeConverter());
		return conversionService;
	}

	@Autowired
	private RootAndIntermediateCertificateExpiryTasklet rootAndIntermediateCertificateExpiryTasklet;

	@Autowired
	private PartnerCertificateExpiryTasklet partnerCertificateExpiryTasklet;

	@Autowired
	private WeeklyNotificationsTasklet weeklyNotificationsTasklet;

	@Autowired
	private DeletePastNotificationsTasklet deletePastNotificationsTasklet;

	@Autowired
	private FTMChipCertificateExpiryTasklet ftmChipCertificateExpiryTasklet;

	@Autowired
	private SbiExpiryTasklet sbiExpiryTasklet;

	@Autowired
	private ApiKeyExpiryAutoDeactivationTasklet apiKeyExpiryAutoDeactivationTasklet;

	@Autowired
	private ApiKeyExpiryTasklet apiKeyExpiryTasklet;

	@Autowired
	private SbiExpiryAutoDeactivationTasklet sbiExpiryAutoDeactivationTasklet;

	@Autowired
	private MispLicenseExpiryAutoDeactivationTasklet mispLicenseExpiryAutoDeactivationTasklet;

	@Autowired
	private MispLicenseExpiryTasklet mispLicenseExpiryTasklet;

	@Bean
	public Step rootAndIntermediateCertificateExpiryStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("rootAndIntermediateCertificateExpiryStep", jobRepository)
				.tasklet(rootAndIntermediateCertificateExpiryTasklet, transactionManager).build();
	}

	@Bean
	public Step partnerCertificateExpiryStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("partnerCertificateExpiryStep", jobRepository)
				.tasklet(partnerCertificateExpiryTasklet, transactionManager).build();
	}

	@Bean
	public Step weeklyNotificationsStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository, @Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("weeklyNotificationsStep", jobRepository)
				.tasklet(weeklyNotificationsTasklet, transactionManager).build();
	}

	@Bean
	public Step deletePastNotificationsStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("deletePastNotificationsStep", jobRepository)
				.tasklet(deletePastNotificationsTasklet, transactionManager).build();
	}

	@Bean
	public Step ftmChipExpiryNotificationsStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("ftmChipExpiryNotificationsStep", jobRepository)
				.tasklet(ftmChipCertificateExpiryTasklet, transactionManager).build();
	}

	@Bean
	public Step sbiExpiryNotificationsStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository, @Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("sbiExpiryNotificationsStep", jobRepository)
				.tasklet(sbiExpiryTasklet, transactionManager).build();
	}

	@Bean
	public Step apiKeyExpiryNotificationsStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("apiKeyExpiryNotificationsStep", jobRepository)
				.tasklet(apiKeyExpiryTasklet, transactionManager).build();
	}

	@Bean
	public Step sbiExpiryAutoDeactivationStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
											  @Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("sbiExpiryAutoDeactivationStep", jobRepository)
				.tasklet(sbiExpiryAutoDeactivationTasklet, transactionManager).build();
	}

	@Bean
	public Step apiKeyExpiryAutoDeactivationStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository, @Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("apiKeyExpiryAutoDeactivationStep", jobRepository)
				.tasklet(apiKeyExpiryAutoDeactivationTasklet, transactionManager).build();
	}

	@Bean
	public Step mispLicenseExpiryAutoDeactivationStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository, @Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("mispLicenseExpiryAutoDeactivationStep", jobRepository)
				.tasklet(mispLicenseExpiryAutoDeactivationTasklet, transactionManager).build();
	}

	@Bean
	public Step mispLicenseExpiryNotificationsStep(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier(PMS_TRANSACTION_MANAGER) PlatformTransactionManager transactionManager) {
		return new StepBuilder("mispLicenseExpiryNotificationsStep", jobRepository)
				.tasklet(mispLicenseExpiryTasklet, transactionManager).build();
	}

	@Bean
	public Job rootAndIntermediateCertificateExpiryJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("rootAndIntermediateCertificateExpiryStep") Step rootAndIntermediateCertificateExpiryStep) {
		return new JobBuilder("rootAndIntermediateCertificateExpiryJob", jobRepository)
				.incrementer(new RunIdIncrementer()).start(rootAndIntermediateCertificateExpiryStep).build();
	}

	@Bean
	public Job partnerCertificateExpiryJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("partnerCertificateExpiryStep") Step partnerCertificateExpiryStep) {
		return new JobBuilder("partnerCertificateExpiryJob", jobRepository).incrementer(new RunIdIncrementer())
				.start(partnerCertificateExpiryStep).build();
	}

	@Bean
	public Job weeklyNotificationsJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("weeklyNotificationsStep") Step weeklyNotificationsStep) {
		return new JobBuilder("weeklyNotificationsJob", jobRepository).incrementer(new RunIdIncrementer())
				.start(weeklyNotificationsStep).build();
	}

	@Bean
	public Job deletePastNotificationsJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("deletePastNotificationsStep") Step deletePastNotificationsStep) {
		return new JobBuilder("deletePastNotificationsStep", jobRepository).incrementer(new RunIdIncrementer())
				.start(deletePastNotificationsStep).build();
	}

	@Bean
	public Job ftmChipExpiryNotificationsJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("ftmChipExpiryNotificationsStep") Step ftmChipExpiryNotificationsStep) {
		return new JobBuilder("ftmChipExpiryNotificationsStep", jobRepository).incrementer(new RunIdIncrementer())
				.start(ftmChipExpiryNotificationsStep).build();
	}

	@Bean
	public Job sbiExpiryNotificationsJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("sbiExpiryNotificationsStep") Step sbiExpiryNotificationsStep) {
		return new JobBuilder("sbiExpiryNotificationsStep", jobRepository).incrementer(new RunIdIncrementer())
				.start(sbiExpiryNotificationsStep).build();
	}

	@Bean
	public Job apiKeyExpiryNotificationsJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("apiKeyExpiryNotificationsStep") Step apiKeyExpiryNotificationsStep) {
		return new JobBuilder("apiKeyExpiryNotificationsStep", jobRepository).incrementer(new RunIdIncrementer())
				.start(apiKeyExpiryNotificationsStep).build();
	}

	@Bean
	public Job sbiExpiryAutoDeactivationJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
											@Qualifier("sbiExpiryAutoDeactivationStep") Step sbiExpiryAutoDeactivationStep) {
		return new JobBuilder("sbiExpiryAutoDeactivationStep", jobRepository).incrementer(new RunIdIncrementer())
				.start(sbiExpiryAutoDeactivationStep).build();
	}

	@Bean
	public Job apiKeyExpiryAutoDeactivationJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("apiKeyExpiryAutoDeactivationStep") Step apiKeyExpiryAutoDeactivationStep) {
		return new JobBuilder("apiKeyExpiryAutoDeactivationJob", jobRepository)
				.incrementer(new RunIdIncrementer())
				.start(apiKeyExpiryAutoDeactivationStep)
				.build();
	}

	@Bean
	public Job mispLicenseExpiryAutoDeactivationJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("mispLicenseExpiryAutoDeactivationStep") Step mispLicenseExpiryAutoDeactivationStep) {
		return new JobBuilder("mispLicenseExpiryAutoDeactivationJob", jobRepository)
				.incrementer(new RunIdIncrementer())
				.start(mispLicenseExpiryAutoDeactivationStep)
				.build();
	}

	@Bean
	public Job mispLicenseExpiryNotificationsJob(@Qualifier(PMS_JOB_REPOSITORY) JobRepository jobRepository,
			@Qualifier("mispLicenseExpiryNotificationsStep") Step mispLicenseExpiryNotificationsStep) {
		return new JobBuilder("mispLicenseExpiryNotificationsJob", jobRepository)
				.incrementer(new RunIdIncrementer())
				.start(mispLicenseExpiryNotificationsStep)
				.build();
	}
}
