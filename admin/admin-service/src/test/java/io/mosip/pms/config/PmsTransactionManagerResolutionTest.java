package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionAttribute;

import io.mosip.pms.common.entity.NotificationEntity;
import io.mosip.pms.partner.service.impl.PartnerServiceImpl;
import io.mosip.pms.tasklets.service.EmailNotificationService;

/**
 * In admin-service the {@code @Primary} transaction manager is admin's {@code masterTxManager}, so a PMS
 * {@code @Transactional} that names no manager would run against the master database instead of {@code mosip_pms}.
 * These tests resolve every PMS transaction attribute the way Spring does at run time and require
 * {@code pmsTransactionManager} on each one.
 */
public class PmsTransactionManagerResolutionTest {

	private static final String PMS_TRANSACTION_MANAGER = "pmsTransactionManager";

	private final AnnotationTransactionAttributeSource source = new AnnotationTransactionAttributeSource();

	@Test
	public void everyPmsTransactionalMethodUsesThePmsTransactionManager() throws Exception {
		Map<String, String> wrong = new TreeMap<>();
		int resolved = 0;
		for (Class<?> type : pmsClasses()) {
			for (Method method : type.getDeclaredMethods()) {
				if (method.isSynthetic() || method.isBridge()) {
					continue;
				}
				TransactionAttribute attribute = source.getTransactionAttribute(method, type);
				if (attribute == null) {
					continue;
				}
				resolved++;
				if (!PMS_TRANSACTION_MANAGER.equals(attribute.getQualifier())) {
					wrong.put(type.getName() + "#" + method.getName(), String.valueOf(attribute.getQualifier()));
				}
			}
		}
		assertTrue("no transactional PMS method found: the scan is broken", resolved > 0);
		assertEquals("PMS methods whose transaction manager is not " + PMS_TRANSACTION_MANAGER, Map.of(), wrong);
	}

	@Test
	public void aClassLevelPmsTransactionalResolvesToThePmsTransactionManager() {
		Method method = firstPublicMethod(PartnerServiceImpl.class);
		TransactionAttribute attribute = source.getTransactionAttribute(method, PartnerServiceImpl.class);
		assertNotNull(attribute);
		assertEquals(PMS_TRANSACTION_MANAGER, attribute.getQualifier());
	}

	/**
	 * Same as standalone PMS: the method carries {@code javax.transaction.Transactional}, which Spring 7 does not
	 * read, so it gets no transaction of its own and its saves join the calling batch step's PMS transaction.
	 */
	@Test
	public void emailNotificationKeepsNoTransactionOfItsOwn() throws Exception {
		Method method = EmailNotificationService.class.getMethod("sendEmailNotification", NotificationEntity.class,
				String.class);
		assertNull(source.getTransactionAttribute(method, EmailNotificationService.class));
	}

	private static Method firstPublicMethod(Class<?> type) {
		for (Method method : type.getDeclaredMethods()) {
			if (Modifier.isPublic(method.getModifiers()) && !method.isSynthetic()) {
				return method;
			}
		}
		throw new AssertionError("no public method on " + type.getName());
	}

	/**
	 * Concrete PMS main classes. Spring Data repository interfaces are left out: their {@code @Transactional} takes
	 * the {@code transactionManagerRef} of their {@code @EnableJpaRepositories}, not the {@code @Primary} manager.
	 */
	private static List<Class<?>> pmsClasses() throws ClassNotFoundException {
		ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
			@Override
			protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
				return beanDefinition.getMetadata().isIndependent() && !beanDefinition.getMetadata().isInterface();
			}
		};
		TypeFilter any = (reader, factory) -> true;
		scanner.addIncludeFilter(any);
		ClassLoader loader = PmsTransactionManagerResolutionTest.class.getClassLoader();
		List<Class<?>> classes = new ArrayList<>();
		for (BeanDefinition definition : scanner.findCandidateComponents("io.mosip.pms")) {
			Class<?> type = Class.forName(definition.getBeanClassName(), false, loader);
			if (!Repository.class.isAssignableFrom(type) && type.getProtectionDomain().getCodeSource() != null
					&& !type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
				classes.add(type);
			}
		}
		return classes;
	}
}
