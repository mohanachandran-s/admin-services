/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.AbstractFilterRegistrationBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.boot.web.servlet.ServletContextInitializerBeans;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.Ordered;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.method.ControllerAdviceBean;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.kernel.authcodeflowproxy.api.controller.LoginController;
import io.mosip.pms.exception.PartnerServiceResponseExceptionHandler;
import io.mosip.pms.partner.controller.PartnerServiceController;
import io.mosip.pms.partner.exception.PartnerServiceException;
import io.mosip.pms.policy.controller.PolicyManagementController;
import io.mosip.pms.test.PartnerManagementServiceTest;

/**
 * PMS-INTO-ADMIN: the PMS-only scan (the PMS test application) registers the base
 * {@link PartnerServiceResponseExceptionHandler} (every controller) and lets Spring Boot register the
 * ReqResFilter; the merged import ({@link PmsModuleImportConfig}) registers {@link PmsEmbeddedExceptionAdvice} for
 * {@code io.mosip.pms} controllers only, and the partner ReqResFilter through {@link PmsReqResFilterConfig}
 * ({@code pmsReqResFilter}).
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = PartnerManagementServiceTest.class)
public class PmsExceptionAdviceSelectionTest {

	@Autowired
	private ApplicationContext applicationContext;

	@Autowired
	private ConfigurableListableBeanFactory beanFactory;

	@Autowired
	private RequestMappingHandlerAdapter requestMappingHandlerAdapter;

	private static List<ControllerAdviceBean> pmsAdvices(ApplicationContext context) {
		List<ControllerAdviceBean> advices = new ArrayList<>();
		for (ControllerAdviceBean advice : ControllerAdviceBean.findAnnotatedBeans(context)) {
			if (PartnerServiceResponseExceptionHandler.class.isAssignableFrom(advice.getBeanType())) {
				advices.add(advice);
			}
		}
		return advices;
	}

	/** Scans the PMS exception package the way the PMS-only application scan does. */
	private static AnnotationConfigApplicationContext scanExceptionPackage() {
		AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
		context.registerBean(ObjectMapper.class);
		context.scan("io.mosip.pms.exception");
		context.refresh();
		return context;
	}

	/** Registers the embedded advice the way the merged import does, with the given module switch value. */
	private static AnnotationConfigApplicationContext importEmbeddedAdvice(String enabled) {
		MockEnvironment environment = new MockEnvironment();
		if (enabled != null) {
			environment.setProperty(PmsModuleImportConfig.ENABLED_PROPERTY, enabled);
		}
		AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
		context.setEnvironment(environment);
		context.registerBean(ObjectMapper.class);
		context.register(PmsEmbeddedExceptionAdvice.class);
		context.refresh();
		return context;
	}

	@Test
	public void pmsOnlyContextUsesTheBaseHandlerForEveryController() {
		List<ControllerAdviceBean> advices = pmsAdvices(applicationContext);
		assertEquals(advices.toString(), 1, advices.size());
		assertSame(PartnerServiceResponseExceptionHandler.class, advices.get(0).getBeanType());
		assertTrue(advices.get(0).isApplicableToBeanType(PartnerServiceController.class));
		assertTrue(advices.get(0).isApplicableToBeanType(PolicyManagementController.class));
		assertTrue(advices.get(0).isApplicableToBeanType(LoginController.class));
		assertTrue(applicationContext.getBeansOfType(PmsEmbeddedExceptionAdvice.class).isEmpty());
	}

	@Test
	public void scanAndImportSelectTheAdvice() {
		try (AnnotationConfigApplicationContext context = scanExceptionPackage()) {
			List<ControllerAdviceBean> advices = pmsAdvices(context);
			assertEquals(advices.toString(), 1, advices.size());
			assertSame(PartnerServiceResponseExceptionHandler.class, advices.get(0).getBeanType());
		}
		for (String enabled : Arrays.asList(null, "true", "TRUE")) {
			try (AnnotationConfigApplicationContext context = importEmbeddedAdvice(enabled)) {
				List<ControllerAdviceBean> advices = pmsAdvices(context);
				assertEquals(String.valueOf(enabled), 1, advices.size());
				assertSame(String.valueOf(enabled), PmsEmbeddedExceptionAdvice.class, advices.get(0).getBeanType());
			}
		}
		for (String disabled : Arrays.asList("false", "yes", "")) {
			try (AnnotationConfigApplicationContext context = importEmbeddedAdvice(disabled)) {
				assertTrue(disabled, pmsAdvices(context).isEmpty());
			}
		}
	}

	@Test
	public void embeddedAdviceAppliesToPmsControllersOnly() {
		try (AnnotationConfigApplicationContext context = importEmbeddedAdvice(null)) {
			ControllerAdviceBean advice = pmsAdvices(context).get(0);
			assertTrue(advice.isApplicableToBeanType(PartnerServiceController.class));
			assertTrue(advice.isApplicableToBeanType(PolicyManagementController.class));
			assertFalse(advice.isApplicableToBeanType(LoginController.class));
		}
	}

	/**
	 * The embedded advice only inherits the exception handlers, so its error bodies are the base class bodies; its
	 * own methods are the delegates the host calls for unmapped paths, 405 and 415, never exception handlers.
	 */
	@Test
	public void embeddedAdviceDeclaresNoHandlersOfItsOwn() {
		List<String> delegates = new ArrayList<>();
		for (Method method : PmsEmbeddedExceptionAdvice.class.getDeclaredMethods()) {
			assertFalse(method.toString(), AnnotatedElementUtils.hasAnnotation(method, ExceptionHandler.class));
			if (!method.isSynthetic()) {
				delegates.add(method.getName());
			}
		}
		delegates.sort(null);
		assertEquals(Arrays.asList("handleMediaTypeNotSupported", "handleMethodNotSupported", "handleUnmappedRequest"),
				delegates);
		assertSame(PartnerServiceResponseExceptionHandler.class, PmsEmbeddedExceptionAdvice.class.getSuperclass());
	}

	/**
	 * Resolves the exception raised by the handler through the embedded advice only, writing with the message
	 * converters of the application context.
	 */
	private MockHttpServletResponse resolveWithEmbeddedAdvice(Object handler, String method, Exception ex)
			throws Exception {
		try (StaticWebApplicationContext context = new StaticWebApplicationContext()) {
			context.registerSingleton("pmsEmbeddedExceptionAdvice", PmsEmbeddedExceptionAdvice.class);
			context.refresh();
			ExceptionHandlerExceptionResolver resolver = new ExceptionHandlerExceptionResolver();
			resolver.setApplicationContext(context);
			resolver.setMessageConverters(requestMappingHandlerAdapter.getMessageConverters());
			resolver.afterPropertiesSet();
			MockHttpServletResponse response = new MockHttpServletResponse();
			HandlerMethod handlerMethod = new HandlerMethod(handler, handler.getClass().getMethod(method));
			if (resolver.resolveException(new MockHttpServletRequest(), response, handlerMethod, ex) == null) {
				return null;
			}
			return response;
		}
	}

	@Test
	public void embeddedAdviceKeepsThePartnerErrorBody() throws Exception {
		ObjectMapper objectMapper = new ObjectMapper();
		MockHttpServletResponse response = resolveWithEmbeddedAdvice(new PmsHandler(), "handle",
				new PartnerServiceException("PMS_PRT_TEST", "partner not found"));
		assertNotNull(response);
		assertEquals(200, response.getStatus());
		JsonNode body = objectMapper.readTree(response.getContentAsString());
		assertEquals("mosip.partnermanagement", body.path("id").asText());
		assertEquals("1.0", body.path("version").asText());
		assertEquals(1, body.path("errors").size());
		assertEquals("PMS_PRT_TEST", body.path("errors").get(0).path("errorCode").asText());
		assertEquals("partner not found", body.path("errors").get(0).path("message").asText());

		response = resolveWithEmbeddedAdvice(new PmsHandler(), "handle", new IllegalStateException("boom"));
		assertNotNull(response);
		assertEquals(200, response.getStatus());
		body = objectMapper.readTree(response.getContentAsString());
		assertTrue(body.toString(), body.path("errors").get(0).path("errorCode").isNull()
				|| body.path("errors").get(0).path("errorCode").isMissingNode());
		assertEquals("boom", body.path("errors").get(0).path("message").asText());
	}

	/** Outside {@code io.mosip.pms} the embedded advice does not answer (admin keeps its own advices). */
	@Test
	public void embeddedAdviceLeavesNonPmsHandlersAlone() throws Exception {
		assertNull(resolveWithEmbeddedAdvice(new Object(), "toString",
				new PartnerServiceException("PMS_PRT_TEST", "partner not found")));
		assertNull(resolveWithEmbeddedAdvice(new Object(), "toString", new IllegalStateException("boom")));
	}

	@Test
	public void pmsOnlyContextHasNoPmsReqResFilterRegistrationBean() {
		assertFalse(applicationContext.containsBean("pmsReqResFilterRegistration"));
		assertTrue(applicationContext.getBeansOfType(PmsReqResFilterConfig.class).isEmpty());
		assertEquals(1, applicationContext.getBeansOfType(ReqResFilter.class).size());
	}

	/**
	 * PMS-only context: Spring Boot registers the ReqResFilter bean itself (name reqResFilter, order
	 * LOWEST_PRECEDENCE, after every registration bean of the same order), so it is registered once and runs last,
	 * after the websub intentVerificationFilterBean.
	 */
	@Test
	public void pmsOnlyReqResFilterIsRegisteredOnceAndRunsLast() {
		List<String> filters = new ArrayList<>();
		int reqResFilterCount = 0;
		for (ServletContextInitializer initializer : new ServletContextInitializerBeans(beanFactory)) {
			if (initializer instanceof AbstractFilterRegistrationBean<?> filterRegistration) {
				filters.add(filterRegistration.getFilterName() + "@" + filterRegistration.getOrder());
				if (filterRegistration.getFilter() instanceof ReqResFilter) {
					reqResFilterCount++;
				}
			}
		}
		assertEquals(filters.toString(), 1, reqResFilterCount);
		assertEquals(filters.toString(), "reqResFilter@" + Ordered.LOWEST_PRECEDENCE,
				filters.get(filters.size() - 1));
		assertEquals(filters.toString(), filters.size(), new LinkedHashSet<>(filters).size());
	}

	@Test
	@SuppressWarnings("unchecked")
	public void mergedReqResFilterUsesConfiguredPatternsAndPmsName() {
		MockEnvironment environment = new MockEnvironment()
				.withProperty(PmsReqResFilterConfig.URL_PATTERNS_PROPERTY, "/v1/partnermanager/*, /v1/policymanager/*");
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.setEnvironment(environment);
			context.register(ReqResFilter.class, PmsReqResFilterConfig.class);
			context.refresh();
			Map<String, FilterRegistrationBean> registrations = context.getBeansOfType(FilterRegistrationBean.class);
			assertEquals(registrations.keySet().toString(), 1, registrations.size());
			FilterRegistrationBean<ReqResFilter> registration = registrations.get("pmsReqResFilterRegistration");
			assertEquals(PmsReqResFilterConfig.EMBEDDED_FILTER_NAME, registration.getFilterName());
			assertEquals(new LinkedHashSet<>(Arrays.asList("/v1/partnermanager/*", "/v1/policymanager/*")),
					registration.getUrlPatterns());
			assertSame(context.getBean(ReqResFilter.class), registration.getFilter());
		}
	}

	/** A handler in the PMS package tree (not a controller bean), for the embedded advice scope. */
	public static class PmsHandler {

		public String handle() {
			return "unused";
		}
	}
}
