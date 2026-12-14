package io.mosip.mergedtest.pms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.method.ControllerAdviceBean;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.kernel.auth.defaultadapter.exception.AuthAdapterExceptionHandler;
import io.mosip.kernel.authcodeflowproxy.api.exception.AuthCodeProxyExceptionHandler;
import io.mosip.mergedadmin.AdminBootApplication;
import io.mosip.pms.config.PmsEmbeddedExceptionAdvice;
import io.mosip.pms.config.PmsMethodNotAllowedAdvice;
import io.mosip.pms.config.PmsModuleConfiguration;
import io.mosip.pms.config.PmsModuleScanFilter;
import io.mosip.pms.config.PmsPolicyAdviceOrderPostProcessor;
import io.mosip.pms.policy.errorMessages.ApiExceptionHandler;

/**
 * FCR1-1: in admin-service the policy error handler of PMS is consulted before the kernel's
 * {@code AuthAdapterExceptionHandler} and {@code AuthCodeProxyExceptionHandler} (all three
 * {@code @Order(HIGHEST_PRECEDENCE)}), as in standalone PMS, and the order of every other advice is kept.
 * <p>
 * The bean definitions are registered as admin-service registers them: the {@code @ComponentScan} of
 * {@link AdminBootApplication} first, then the imported PMS scan ({@link PmsModuleConfiguration} with
 * {@link PmsModuleScanFilter}), then the imported PMS advices.
 * </p>
 */
public class PmsPolicyAdviceOrderTest {

	private static final String ADAPTER_PACKAGE = "io.mosip.kernel.auth.defaultadapter";

	@Test
	public void withoutThePostProcessorTheKernelAdvicesComeFirst() {
		List<Class<?>> order = resolverOrder(false);
		assertTrue(order.toString(), order.indexOf(AuthAdapterExceptionHandler.class) < order.indexOf(ApiExceptionHandler.class));
		assertTrue(order.toString(), order.indexOf(AuthCodeProxyExceptionHandler.class) < order.indexOf(ApiExceptionHandler.class));
	}

	@Test
	public void policyAdviceIsConsultedBeforeBothKernelAdvices() {
		List<Class<?>> order = resolverOrder(true);
		int policy = order.indexOf(ApiExceptionHandler.class);
		assertTrue(order.toString(), policy >= 0);
		assertTrue(order.toString(), policy < order.indexOf(AuthAdapterExceptionHandler.class));
		assertTrue(order.toString(), policy < order.indexOf(AuthCodeProxyExceptionHandler.class));
	}

	@Test
	public void everyOtherAdviceKeepsItsOrder() {
		try (GenericApplicationContext context = context()) {
			registerAsAdminService(context, new AnnotationTypeFilter(ControllerAdvice.class));
			List<String> before = new ArrayList<>(Arrays.asList(context.getBeanDefinitionNames()));
			assertTrue(before.toString(), before.contains(PmsPolicyAdviceOrderPostProcessor.POLICY_ADVICE_BEAN));
			assertTrue(before.toString(), before.stream().anyMatch(name -> name.toLowerCase().contains("masterdata")));

			List<String> moved = invokeMove(context);

			List<String> after = Arrays.asList(context.getBeanDefinitionNames());
			assertFalse(moved.isEmpty());
			assertEquals(before.size(), after.size());
			List<String> othersBefore = advices(before);
			List<String> othersAfter = advices(after);
			assertTrue(othersBefore.toString(), othersBefore.size() > 3);
			assertEquals(othersBefore, othersAfter);
			int policy = after.indexOf(PmsPolicyAdviceOrderPostProcessor.POLICY_ADVICE_BEAN);
			for (String name : moved) {
				assertTrue(name, after.indexOf(name) > policy);
			}
			assertTrue(moved.toString(), moved.contains(AuthAdapterExceptionHandler.class.getName())
					|| moved.stream().anyMatch(name -> name.toLowerCase().contains("authadapter")));
		}
	}

	@Test
	public void withoutThePolicyAdviceNothingMoves() {
		try (GenericApplicationContext context = context()) {
			context.registerBeanDefinition("kernelAdvice", new RootBeanDefinition(AuthAdapterExceptionHandler.class));
			assertTrue(invokeMove(context).isEmpty());
			assertEquals(List.of("kernelAdvice"), Arrays.asList(context.getBeanDefinitionNames()));
		}
	}

	/** The advice names other than the policy one, in order (the scanners' own processors are left out). */
	private static List<String> advices(List<String> names) {
		return names.stream().filter(name -> !name.startsWith("org.springframework.")
				&& !PmsPolicyAdviceOrderPostProcessor.POLICY_ADVICE_BEAN.equals(name)).toList();
	}

	private static List<String> invokeMove(GenericApplicationContext context) {
		return PmsPolicyAdviceOrderPostProcessor.moveAdvicesBehindPolicyAdvice(context,
				PmsPolicyAdviceOrderTest.class.getClassLoader());
	}

	private static List<Class<?>> resolverOrder(boolean withPostProcessor) {
		try (GenericApplicationContext context = context()) {
			TypeFilter adviceTypes = (reader, factory) -> {
				String name = reader.getClassMetadata().getClassName();
				return name.equals(ApiExceptionHandler.class.getName())
						|| name.equals(AuthAdapterExceptionHandler.class.getName())
						|| name.equals(AuthCodeProxyExceptionHandler.class.getName());
			};
			registerAsAdminService(context, adviceTypes);
			context.registerBean(ObjectMapper.class);
			if (withPostProcessor) {
				context.addBeanFactoryPostProcessor(new PmsPolicyAdviceOrderPostProcessor());
			}
			context.refresh();
			ExceptionHandlerExceptionResolver resolver = new ExceptionHandlerExceptionResolver();
			resolver.setApplicationContext(context);
			resolver.afterPropertiesSet();
			List<Class<?>> order = new ArrayList<>();
			for (ControllerAdviceBean advice : resolver.getExceptionHandlerAdviceCache().keySet()) {
				order.add(advice.getBeanType());
			}
			assertTrue(order.toString(), order.contains(AuthAdapterExceptionHandler.class));
			assertTrue(order.toString(), order.contains(AuthCodeProxyExceptionHandler.class));
			assertTrue(order.toString(), order.contains(ApiExceptionHandler.class));
			return order;
		}
	}

	private static GenericApplicationContext context() {
		GenericApplicationContext context = new GenericApplicationContext();
		context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("adapter",
				java.util.Map.of("mosip.auth.adapter.impl.basepackage", ADAPTER_PACKAGE)));
		return context;
	}

	/** Main class scan, then the imported PMS scan, then the imported PMS advices, all limited to {@code include}. */
	private static void registerAsAdminService(GenericApplicationContext context, TypeFilter include) {
		ClassPathBeanDefinitionScanner main = new ClassPathBeanDefinitionScanner(context, false);
		main.addIncludeFilter(include);
		main.scan(resolved(context, AdminBootApplication.class.getAnnotation(ComponentScan.class).value()));

		ClassPathBeanDefinitionScanner pms = new ClassPathBeanDefinitionScanner(context, false);
		pms.addIncludeFilter(include);
		PmsModuleScanFilter scanFilter = new PmsModuleScanFilter();
		scanFilter.setBeanFactory(context.getBeanFactory());
		pms.addExcludeFilter(scanFilter);
		pms.addExcludeFilter(new AssignableTypeFilter(io.mosip.pms.service.PartnerManagementService.class));
		pms.scan(resolved(context, PmsModuleConfiguration.class.getAnnotation(ComponentScan.class).basePackages()));

		if (include instanceof AnnotationTypeFilter) {
			context.registerBeanDefinition(PmsEmbeddedExceptionAdvice.class.getName(),
					new RootBeanDefinition(PmsEmbeddedExceptionAdvice.class));
			context.registerBeanDefinition(PmsMethodNotAllowedAdvice.class.getName(),
					new RootBeanDefinition(PmsMethodNotAllowedAdvice.class));
		}
	}

	private static String[] resolved(GenericApplicationContext context, String[] packages) {
		return Arrays.stream(packages).map(context.getEnvironment()::resolveRequiredPlaceholders).toArray(String[]::new);
	}
}
