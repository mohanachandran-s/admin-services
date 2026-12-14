/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.test.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.configuration.BatchConfigurationException;
import org.springframework.batch.core.configuration.JobRegistry;
import org.springframework.batch.core.converter.JobParametersConverter;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.ExecutionContextSerializer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.batch.autoconfigure.BatchConversionServiceCustomizer;
import org.springframework.boot.batch.jdbc.autoconfigure.BatchJdbcProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import io.mosip.pms.config.BatchJobConfig;
import io.mosip.pms.test.PartnerManagementServiceTest;

/**
 * PMS-INTO-ADMIN batch 6: the PMS Steps, Jobs and scheduler run on the
 * PMS-named batch infrastructure ({@code pmsJobRepository},
 * {@code pmsJobLauncher}) on {@code pmsDataSource}/{@code pmsTransactionManager}
 * with the default {@code BATCH_} tables, while by-type lookups (what a host
 * application such as admin-service does) still get Boot's own
 * {@code jobRepository}/{@code jobOperator}. Job names and steps are unchanged.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = PartnerManagementServiceTest.class)
public class PmsBatchConfigTest {

	/** Job bean name to job name, as built before batch 6 (some job names are the step names). */
	private static final Map<String, String> JOBS = new LinkedHashMap<>();

	static {
		JOBS.put("rootAndIntermediateCertificateExpiryJob", "rootAndIntermediateCertificateExpiryJob");
		JOBS.put("partnerCertificateExpiryJob", "partnerCertificateExpiryJob");
		JOBS.put("weeklyNotificationsJob", "weeklyNotificationsJob");
		JOBS.put("deletePastNotificationsJob", "deletePastNotificationsStep");
		JOBS.put("ftmChipExpiryNotificationsJob", "ftmChipExpiryNotificationsStep");
		JOBS.put("sbiExpiryNotificationsJob", "sbiExpiryNotificationsStep");
		JOBS.put("apiKeyExpiryNotificationsJob", "apiKeyExpiryNotificationsStep");
		JOBS.put("sbiExpiryAutoDeactivationJob", "sbiExpiryAutoDeactivationStep");
		JOBS.put("apiKeyExpiryAutoDeactivationJob", "apiKeyExpiryAutoDeactivationJob");
		JOBS.put("mispLicenseExpiryAutoDeactivationJob", "mispLicenseExpiryAutoDeactivationJob");
		JOBS.put("mispLicenseExpiryNotificationsJob", "mispLicenseExpiryNotificationsJob");
	}

	private static final String[] STEPS = { "rootAndIntermediateCertificateExpiryStep", "partnerCertificateExpiryStep",
			"weeklyNotificationsStep", "deletePastNotificationsStep", "ftmChipExpiryNotificationsStep",
			"sbiExpiryNotificationsStep", "apiKeyExpiryNotificationsStep", "sbiExpiryAutoDeactivationStep",
			"apiKeyExpiryAutoDeactivationStep", "mispLicenseExpiryAutoDeactivationStep",
			"mispLicenseExpiryNotificationsStep" };

	@Autowired
	private ConfigurableApplicationContext applicationContext;

	@Autowired
	@Qualifier(BatchJobConfig.PMS_JOB_REPOSITORY)
	private JobRepository pmsJobRepository;

	@Autowired
	@Qualifier(BatchJobConfig.PMS_JOB_LAUNCHER)
	private JobOperator pmsJobLauncher;

	@Autowired
	@Qualifier("pmsTransactionManager")
	private PlatformTransactionManager pmsTransactionManager;

	@Autowired
	@Qualifier("pmsDataSource")
	private DataSource pmsDataSource;

	@Test
	public void pmsBatchBeansAreNotDefaultCandidates() {
		for (String name : new String[] { BatchJobConfig.PMS_JOB_REPOSITORY, BatchJobConfig.PMS_JOB_LAUNCHER }) {
			assertFalse(name, ((AbstractBeanDefinition) applicationContext.getBeanFactory().getBeanDefinition(name))
					.isDefaultCandidate());
		}
		JobRepository byType = applicationContext.getBean(JobRepository.class);
		assertSame(applicationContext.getBean("jobRepository"), byType);
		assertNotSame(pmsJobRepository, byType);
		JobOperator operatorByType = applicationContext.getBean(JobOperator.class);
		assertSame(applicationContext.getBean("jobOperator"), operatorByType);
		assertNotSame(pmsJobLauncher, operatorByType);
	}

	@Test
	public void stepsUsePmsJobRepositoryAndTransactionManager() {
		for (String name : STEPS) {
			Step step = applicationContext.getBean(name, Step.class);
			assertEquals(name, step.getName());
			assertSame(name, pmsJobRepository, ReflectionTestUtils.getField(step, "jobRepository"));
			assertSame(name, pmsTransactionManager, ReflectionTestUtils.getField(step, "transactionManager"));
		}
	}

	@Test
	public void jobsKeepTheirNamesAndUsePmsJobRepository() {
		assertEquals(11, JOBS.size());
		for (Map.Entry<String, String> entry : JOBS.entrySet()) {
			Job job = applicationContext.getBean(entry.getKey(), Job.class);
			assertEquals(entry.getKey(), entry.getValue(), job.getName());
			assertSame(entry.getKey(), pmsJobRepository, ReflectionTestUtils.getField(job, "jobRepository"));
		}
	}

	@Test
	public void schedulerUsesPmsJobLauncher() {
		Object scheduler = AopTestUtils.getUltimateTargetObject(applicationContext.getBean("batchJobScheduler"));
		assertSame(pmsJobLauncher, ReflectionTestUtils.getField(scheduler, "jobLauncher"));
		assertTrue(pmsJobLauncher instanceof JobLauncher);
	}

	@Test
	public void pmsJobRunsAgainstDefaultBatchTablesOnPmsDataSource() throws Exception {
		JdbcTemplate jdbc = new JdbcTemplate(pmsDataSource);
		Integer tables = jdbc.queryForObject(
				"SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'BATCH_JOB_INSTANCE'", Integer.class);
		if (tables == null || tables == 0) {
			new ResourceDatabasePopulator(new ClassPathResource("org/springframework/batch/core/schema-h2.sql"))
					.execute(pmsDataSource);
		}
		Step step = new StepBuilder("pmsBatchConfigTestStep", pmsJobRepository)
				.tasklet((contribution, chunkContext) -> RepeatStatus.FINISHED, pmsTransactionManager).build();
		Job job = new JobBuilder("pmsBatchConfigTestJob", pmsJobRepository).start(step).build();

		JobExecution execution = pmsJobLauncher.run(job,
				new JobParametersBuilder().addLong("updateStatusTime", System.currentTimeMillis()).toJobParameters());

		assertEquals(BatchStatus.COMPLETED, execution.getStatus());
		Integer instances = jdbc.queryForObject(
				"SELECT COUNT(*) FROM BATCH_JOB_INSTANCE WHERE JOB_NAME = 'pmsBatchConfigTestJob'", Integer.class);
		assertTrue(instances != null && instances >= 1);
		Integer steps = jdbc.queryForObject(
				"SELECT COUNT(*) FROM BATCH_STEP_EXECUTION WHERE STEP_NAME = 'pmsBatchConfigTestStep' AND STATUS = 'COMPLETED'",
				Integer.class);
		assertTrue(steps != null && steps >= 1);
	}

	@Test
	public void jobRepositoryFailureIsABatchConfigurationException() throws SQLException {
		DataSource broken = mock(DataSource.class);
		when(broken.getConnection()).thenThrow(new SQLException("no database"));
		try {
			new BatchJobConfig().pmsJobRepository(broken, pmsTransactionManager,
					emptyProvider(BatchJdbcProperties.class), emptyProvider(BatchConversionServiceCustomizer.class),
					emptyProvider(ExecutionContextSerializer.class));
			fail("expected BatchConfigurationException");
		} catch (BatchConfigurationException e) {
			assertEquals("Unable to configure the PMS job repository", e.getMessage());
		}
	}

	@Test
	public void jobLauncherFailureIsABatchConfigurationException() {
		try {
			new BatchJobConfig().pmsJobLauncher(null, pmsTransactionManager, emptyProvider(JobRegistry.class),
					emptyProvider(JobParametersConverter.class), applicationContext);
			fail("expected BatchConfigurationException");
		} catch (BatchConfigurationException e) {
			assertEquals("Unable to configure the PMS job launcher", e.getMessage());
		}
	}

	@Test
	public void duplicateJobNameIsABatchConfigurationException() {
		Job first = applicationContext.getBean("weeklyNotificationsJob", Job.class);
		ApplicationContext context = mock(ApplicationContext.class);
		when(context.getBeansOfType(Job.class)).thenReturn(Map.of("a", first, "b",
				new JobBuilder(first.getName(), pmsJobRepository).start(applicationContext.getBean(STEPS[2], Step.class))
						.build()));
		try {
			new BatchJobConfig().pmsJobLauncher(pmsJobRepository, pmsTransactionManager,
					emptyProvider(JobRegistry.class), emptyProvider(JobParametersConverter.class), context);
			fail("expected BatchConfigurationException");
		} catch (BatchConfigurationException e) {
			assertTrue(String.valueOf(e.getCause()), e.getCause() != null);
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> ObjectProvider<T> emptyProvider(Class<T> type) {
		ObjectProvider<T> provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable(any(Supplier.class)))
				.thenAnswer(invocation -> ((Supplier<T>) invocation.getArgument(0)).get());
		when(provider.orderedStream()).thenAnswer(invocation -> java.util.stream.Stream.empty());
		return provider;
	}
}
