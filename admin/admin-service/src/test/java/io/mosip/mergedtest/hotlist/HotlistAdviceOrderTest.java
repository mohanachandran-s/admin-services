package io.mosip.mergedtest.hotlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.ControllerAdviceBean;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;

import io.mosip.admin.bulkdataupload.contoller.BulkDataUploadController;
import io.mosip.hotlist.config.HotlistModuleConfiguration;
import io.mosip.hotlist.config.HotlistModuleScanFilter;
import io.mosip.hotlist.controller.HotlistController;
import io.mosip.hotlist.exception.HotlistExceptionHandler;
import io.mosip.kernel.auth.defaultadapter.exception.AuthAdapterExceptionHandler;
import io.mosip.masterdata.controller.LanguageController;
import io.mosip.mergedadmin.AdminBootApplication;
import io.mosip.pms.config.PmsEmbeddedExceptionAdvice;
import io.mosip.pms.config.PmsMethodNotAllowedAdvice;
import io.mosip.pms.config.PmsModuleConfiguration;
import io.mosip.pms.config.PmsModuleScanFilter;
import io.mosip.pms.config.PmsPolicyAdviceOrderPostProcessor;

/**
 * HOTLIST-INTO-ADMIN DESIGN section 4b, C2 / O-4: the scope and the place of {@link HotlistExceptionHandler} among the
 * application's controller advices, with the advices registered as admin-service registers them in production (the
 * {@link AdminBootApplication} scan, the auth adapter's package included, then the imported PMS scan and advices, then
 * the imported hotlist scan), PMS off and on. The context tests leave the auth adapter's advice out; this one does
 * not.
 */
class HotlistAdviceOrderTest {

	private static final String ADAPTER_PACKAGE = "io.mosip.kernel.auth.defaultadapter";

	@Test
	void hotlistAdviceIsScopedToHotlistAndOutranksDefaultOrderedAdvices() {
		RestControllerAdvice advice = HotlistExceptionHandler.class.getAnnotation(RestControllerAdvice.class);
		assertEquals(List.of("io.mosip.hotlist"), Arrays.asList(advice.basePackages()));
		assertEquals(Ordered.HIGHEST_PRECEDENCE, HotlistExceptionHandler.class.getAnnotation(Order.class).value());
		for (boolean pms : new boolean[] { false, true }) {
			ControllerAdviceBean hotlist = adviceOf(advices(pms), HotlistExceptionHandler.class);
			assertTrue(hotlist.isApplicableToBeanType(HotlistController.class));
			for (Class<?> other : List.of(BulkDataUploadController.class, LanguageController.class,
					io.mosip.pms.partner.controller.PartnerServiceController.class,
					io.mosip.pms.policy.controller.PolicyManagementController.class)) {
				assertFalse(hotlist.isApplicableToBeanType(other), other.getName());
			}
			// no handler (unmapped path, wrong method before a handler is found): never the hotlist advice
			assertFalse(hotlist.isApplicableToBeanType(null));
		}
	}

	@Test
	void nonHotlistRequestsAreNeverAnsweredByTheHotlistAdvice() {
		for (boolean pms : new boolean[] { false, true }) {
			List<ControllerAdviceBean> advices = advices(pms);
			for (Class<?> controller : List.of(BulkDataUploadController.class, LanguageController.class)) {
				for (Exception exception : List.of(new IllegalStateException("x"), new AccessDeniedException("x"),
						new HttpRequestMethodNotSupportedException("PUT"))) {
					ControllerAdviceBean answering = answering(advices, controller, exception);
					assertFalse(answering != null && answering.getBeanType() == HotlistExceptionHandler.class,
							controller.getSimpleName() + " " + exception.getClass().getSimpleName() + " pms=" + pms);
				}
			}
		}
	}

	@Test
	void hotlistBusinessErrorsAreAnsweredByTheHotlistAdvice() {
		for (boolean pms : new boolean[] { false, true }) {
			assertEquals(HotlistExceptionHandler.class,
					answering(advices(pms), HotlistController.class, new IllegalStateException("x")).getBeanType());
		}
	}

	/**
	 * O-4 probe: the auth adapter's advice has the same order and is registered first (admin's main scan), so it
	 * answers an {@code AccessDeniedException} of a hotlist controller in production, PMS off and on. Standalone hotlist
	 * gave the adapter's answer too: its advice had the default (lowest) order there.
	 */
	@Test
	void accessDeniedOfAHotlistControllerInProductionOrder() {
		for (boolean pms : new boolean[] { false, true }) {
			assertEquals(AuthAdapterExceptionHandler.class,
					answering(advices(pms), HotlistController.class, new AccessDeniedException("x")).getBeanType(),
					"pms=" + pms);
		}
	}

	/** The advice that answers {@code exception} thrown by a handler of {@code controller}, as the MVC resolver picks it. */
	private static ControllerAdviceBean answering(List<ControllerAdviceBean> advices, Class<?> controller,
			Exception exception) {
		for (ControllerAdviceBean advice : advices) {
			if (advice.isApplicableToBeanType(controller)
					&& new ExceptionHandlerMethodResolver(advice.getBeanType()).resolveMethod(exception) != null) {
				return advice;
			}
		}
		return null;
	}

	private static ControllerAdviceBean adviceOf(List<ControllerAdviceBean> advices, Class<?> type) {
		return advices.stream().filter(advice -> advice.getBeanType() == type).findFirst()
				.orElseThrow(() -> new AssertionError(type.getName() + " not among " + advices));
	}

	/** The application's advices in the order the MVC resolver consults them. */
	private static List<ControllerAdviceBean> advices(boolean pms) {
		try (GenericApplicationContext context = new GenericApplicationContext()) {
			context.getEnvironment().getPropertySources().addFirst(
					new MapPropertySource("adapter", Map.of("mosip.auth.adapter.impl.basepackage", ADAPTER_PACKAGE)));
			AnnotationTypeFilter adviceTypes = new AnnotationTypeFilter(ControllerAdvice.class);

			ClassPathBeanDefinitionScanner main = new ClassPathBeanDefinitionScanner(context, false);
			main.addIncludeFilter(adviceTypes);
			main.scan(resolved(context, AdminBootApplication.class.getAnnotation(ComponentScan.class).value()));

			if (pms) {
				ClassPathBeanDefinitionScanner pmsScan = new ClassPathBeanDefinitionScanner(context, false);
				pmsScan.addIncludeFilter(adviceTypes);
				PmsModuleScanFilter scanFilter = new PmsModuleScanFilter();
				scanFilter.setBeanFactory(context.getBeanFactory());
				pmsScan.addExcludeFilter(scanFilter);
				pmsScan.addExcludeFilter(new AssignableTypeFilter(io.mosip.pms.service.PartnerManagementService.class));
				pmsScan.scan(resolved(context,
						PmsModuleConfiguration.class.getAnnotation(ComponentScan.class).basePackages()));
				context.registerBeanDefinition(PmsEmbeddedExceptionAdvice.class.getName(),
						new RootBeanDefinition(PmsEmbeddedExceptionAdvice.class));
				context.registerBeanDefinition(PmsMethodNotAllowedAdvice.class.getName(),
						new RootBeanDefinition(PmsMethodNotAllowedAdvice.class));
			}

			ClassPathBeanDefinitionScanner hotlistScan = new ClassPathBeanDefinitionScanner(context, false);
			hotlistScan.addIncludeFilter(adviceTypes);
			HotlistModuleScanFilter hotlistFilter = new HotlistModuleScanFilter();
			hotlistFilter.setBeanFactory(context.getBeanFactory());
			hotlistScan.addExcludeFilter(hotlistFilter);
			hotlistScan.scan(HotlistModuleConfiguration.BASE_PACKAGE);

			if (pms) {
				PmsPolicyAdviceOrderPostProcessor.moveAdvicesBehindPolicyAdvice(context,
						HotlistAdviceOrderTest.class.getClassLoader());
			}
			// as ControllerAdviceBean.findAnnotatedBeans (definition order, then a stable sort by order) without
			// instantiating the advices: none implements Ordered, so the order is the class's @Order
			List<ControllerAdviceBean> advices = new ArrayList<>();
			for (String name : context.getBeanDefinitionNames()) {
				Class<?> type = context.getBeanFactory().getType(name);
				ControllerAdvice annotation = type == null ? null
						: AnnotatedElementUtils.findMergedAnnotation(type, ControllerAdvice.class);
				if (annotation != null) {
					assertFalse(Ordered.class.isAssignableFrom(type), type.getName());
					advices.add(new ControllerAdviceBean(name, context.getBeanFactory(), annotation));
				}
			}
			advices.sort(Comparator.comparingInt(
					advice -> OrderUtils.getOrder(advice.getBeanType(), Ordered.LOWEST_PRECEDENCE)));
			assertTrue(advices.stream().anyMatch(advice -> advice.getBeanType() == AuthAdapterExceptionHandler.class),
					advices.toString());
			return advices;
		}
	}

	private static String[] resolved(GenericApplicationContext context, String[] packages) {
		return Arrays.stream(packages).map(context.getEnvironment()::resolveRequiredPlaceholders).toArray(String[]::new);
	}
}
