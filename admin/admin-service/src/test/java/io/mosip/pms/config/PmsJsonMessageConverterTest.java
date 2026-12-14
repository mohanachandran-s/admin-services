/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Test;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import io.mosip.pms.common.request.dto.ErrorResponse;
import io.mosip.pms.common.response.dto.ResponseWrapper;
import io.mosip.mergedadmin.common.search.FilterColumnEnum;
import io.mosip.pms.config.PmsJacksonConfig.PmsJsonMessageConverter;
import io.mosip.pms.partner.dto.ApiKeyResponseDto;
import jakarta.servlet.RequestDispatcher;

/**
 * PMS-INTO-ADMIN batch 7a (risk C3, PMS JSON parity): inside admin-service,
 * {@code pmsObjectMapper} writes and reads PMS DTOs exactly as the mapper
 * standalone PMS served with (Boot's {@code jackson2ObjectMapper}), the PMS
 * converter applies only under the PMS prefixes, and none of the PMS beans is
 * picked up by type or hides a Boot default. Only the merged import loads it
 * (DESIGN section 3.2): the PMS module scan leaves it out.
 */
@SuppressWarnings("removal")
public class PmsJsonMessageConverterTest {

	private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 8, 10, 15, 30, 123_000_000);

	/** Standalone PMS: Boot's Jackson 2 auto-configuration only, PMS's (empty) spring.jackson2 properties. */
	private final ApplicationContextRunner standalone = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class));

	/** PMS inside admin-service: admin's own primary ObjectMapper hides Boot's. */
	private final ApplicationContextRunner embedded = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class, TaskExecutionAutoConfiguration.class))
			.withUserConfiguration(PmsJacksonConfig.class, PmsPropertyResolver.class)
			.withBean("serializingObjectMapper", ObjectMapper.class, PmsJsonMessageConverterTest::adminLikeMapper,
					definition -> definition.setPrimary(true));

	/** Methods whose signatures drive the MVC body processor. */
	public static class Endpoints {
		public ResponseWrapper<ApiKeyResponseDto> dto() {
			return sampleWrapper();
		}

		public String text() {
			return "plain";
		}

		public void accept(@RequestBody ApiKeyResponseDto body) {
			// signature only
		}
	}

	@After
	public void resetRequest() {
		RequestContextHolder.resetRequestAttributes();
	}

	/** A mapper that writes dates unlike Boot's, as admin's primary mapper does. */
	private static ObjectMapper adminLikeMapper() {
		return new ObjectMapper().registerModule(new JavaTimeModule());
	}

	private static ApiKeyResponseDto sampleDto() {
		ApiKeyResponseDto dto = new ApiKeyResponseDto();
		dto.setStatus("active");
		dto.setApiKeyLabel("label-1");
		dto.setPartnerId("partner-1");
		dto.setPolicyName("policy");
		dto.setCreatedDateTime(CREATED);
		return dto;
	}

	private static ResponseWrapper<ApiKeyResponseDto> sampleWrapper() {
		ResponseWrapper<ApiKeyResponseDto> wrapper = new ResponseWrapper<>();
		wrapper.setId("mosip.partnermanagement.apikey");
		wrapper.setVersion("1.0");
		wrapper.setResponsetime(CREATED);
		wrapper.setResponse(sampleDto());
		ErrorResponse error = new ErrorResponse();
		error.setErrorCode("PMS_PRT_001");
		wrapper.getErrors().add(error);
		return wrapper;
	}

	private static List<Object> samples() {
		Map<String, Object> mixed = new LinkedHashMap<>();
		mixed.put("enum", FilterColumnEnum.UNIQUE);
		mixed.put("enums", List.of(FilterColumnEnum.ALL, FilterColumnEnum.EMPTY));
		mixed.put("date", new Date(1_765_188_930_123L));
		mixed.put("localDate", LocalDate.of(2026, 12, 8));
		mixed.put("localDateTime", CREATED);
		mixed.put("nothing", null);
		return List.of(sampleWrapper(), sampleDto(), new ApiKeyResponseDto(), mixed);
	}

	private static ObjectMapper standaloneMapper(ApplicationContextRunner runner) {
		AtomicReference<ObjectMapper> mapper = new AtomicReference<>();
		runner.run(context -> {
			assertFalse(context.containsBean(PmsJacksonConfig.PMS_OBJECT_MAPPER));
			mapper.set((ObjectMapper) context.getBean("jackson2ObjectMapper"));
		});
		return mapper.get();
	}

	private static ObjectMapper pmsMapper() {
		AtomicReference<ObjectMapper> mapper = new AtomicReference<>();
		new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class))
				.withUserConfiguration(PmsJacksonConfig.class, PmsPropertyResolver.class)
				.run(context -> mapper.set((ObjectMapper) context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER)));
		return mapper.get();
	}

	@Test
	public void pmsObjectMapperSerializesLikeStandaloneMapper() throws Exception {
		ObjectMapper reference = standaloneMapper(standalone);
		embedded.run(context -> {
			ObjectMapper pms = (ObjectMapper) context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER);
			for (Object sample : samples()) {
				assertEquals(reference.writeValueAsString(sample), pms.writeValueAsString(sample));
			}
			assertEquals(reference.getSerializationConfig().getSerializationFeatures(),
					pms.getSerializationConfig().getSerializationFeatures());
			assertEquals(reference.getDeserializationConfig().getDeserializationFeatures(),
					pms.getDeserializationConfig().getDeserializationFeatures());
			assertEquals(reference.getRegisteredModuleIds(), pms.getRegisteredModuleIds());
			assertEquals(reference.getSerializationConfig().getDefaultPropertyInclusion(),
					pms.getSerializationConfig().getDefaultPropertyInclusion());
			assertEquals(reference.getSerializationConfig().getTimeZone(), pms.getSerializationConfig().getTimeZone());
		});
	}

	@Test
	public void standaloneMapperWireFormatIsPinned() throws Exception {
		ObjectMapper pms = pmsMapper();
		String wrapper = pms.writeValueAsString(sampleWrapper());
		assertTrue(wrapper, wrapper.contains("\"responsetime\":\"2026-12-08T10:15:30.123Z\""));
		assertTrue(wrapper, wrapper.contains("\"createdDateTime\":\"2026-12-08T10:15:30.123\""));
		assertTrue(wrapper, wrapper.contains("\"policyId\":null"));
		assertTrue(wrapper, wrapper.contains("\"metadata\":null"));
		String mixed = pms.writeValueAsString(samples().get(3));
		assertTrue(mixed, mixed.contains("\"enum\":\"UNIQUE\""));
		assertTrue(mixed, mixed.contains("\"enums\":[\"ALL\",\"EMPTY\"]"));
		assertTrue(mixed, mixed.contains("\"date\":\"2025-12-08T10:15:30.123+00:00\""));
		assertTrue(mixed, mixed.contains("\"localDate\":\"2026-12-08\""));
		assertTrue(mixed, mixed.contains("\"nothing\":null"));
	}

	@Test
	public void pmsObjectMapperDeserializesLikeStandaloneMapper() throws Exception {
		ObjectMapper reference = standaloneMapper(standalone);
		ObjectMapper pms = pmsMapper();
		String json = "{\"partnerId\":\"p1\",\"createdDateTime\":\"2026-12-08T10:15:30.123\",\"unknownField\":1}";
		assertEquals(reference.readValue(json, ApiKeyResponseDto.class), pms.readValue(json, ApiKeyResponseDto.class));
		assertEquals(CREATED, pms.readValue(json, ApiKeyResponseDto.class).getCreatedDateTime());
	}

	private static boolean defaultCandidate(ConfigurableListableBeanFactory factory, String name) {
		return ((AbstractBeanDefinition) factory.getBeanDefinition(name)).isDefaultCandidate();
	}

	@Test
	public void embeddedBeansAreNotPickedUpByType() {
		embedded.run(context -> {
			assertSame(context.getBean("serializingObjectMapper"), context.getBean(ObjectMapper.class));
			assertFalse(context.containsBean("jackson2ObjectMapper"));
			assertNotSame(context.getBean("serializingObjectMapper"),
					context.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER));
			assertSame(context.getBean("serializingObjectMapper"), context.getBeanProvider(ObjectMapper.class).getObject());
			assertFalse(defaultCandidate(context.getBeanFactory(), PmsJacksonConfig.PMS_OBJECT_MAPPER));
			assertFalse(defaultCandidate(context.getBeanFactory(), PmsJacksonConfig.PMS_ASYNC_EXECUTOR));
			assertFalse(defaultCandidate(context.getBeanFactory(), PmsJacksonConfig.PMS_JSON_MESSAGE_CONVERTER));
			assertTrue(context.containsBean("applicationTaskExecutor"));
			ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) context
					.getBean(PmsJacksonConfig.PMS_ASYNC_EXECUTOR);
			assertEquals(PmsJacksonConfig.PMS_ASYNC_THREAD_PREFIX, executor.getThreadNamePrefix());
		});
	}

	@Test
	public void embeddedBeansDoNotHideBootDefaults() {
		new ApplicationContextRunner()
				.withConfiguration(
						AutoConfigurations.of(Jackson2AutoConfiguration.class, TaskExecutionAutoConfiguration.class))
				.withUserConfiguration(PmsJacksonConfig.class, PmsPropertyResolver.class).run(context -> {
					assertTrue(context.containsBean("jackson2ObjectMapper"));
					assertSame(context.getBean("jackson2ObjectMapper"), context.getBean(ObjectMapper.class));
					assertTrue(context.containsBean("applicationTaskExecutor"));
					assertTrue(context.containsBean(PmsJacksonConfig.PMS_ASYNC_EXECUTOR));
				});
	}

	@Test
	public void pmsJacksonBeansComeOnlyFromTheMergedImport() {
		standalone.run(context -> {
			assertFalse(context.containsBean(PmsJacksonConfig.PMS_OBJECT_MAPPER));
			assertFalse(context.containsBean(PmsJacksonConfig.PMS_JSON_MESSAGE_CONVERTER));
			assertFalse(context.containsBean(PmsJacksonConfig.PMS_ASYNC_EXECUTOR));
			assertFalse(context.containsBean("pmsJsonMessageConverterConfigurer"));
			assertTrue(context.containsBean("jackson2ObjectMapper"));
		});
		assertFalse(AnnotatedElementUtils.hasAnnotation(PmsJacksonConfig.class, Component.class));
		assertTrue(PmsModuleScanFilter.isMergedWiring(PmsJacksonConfig.class.getName()));
		assertTrue(PmsModuleScanFilter.isMergedWiring(PmsJsonMessageConverter.class.getName()));
		assertTrue(Arrays.asList(PmsModuleImportConfig.class.getAnnotation(Import.class).value())
				.contains(PmsJacksonConfig.class));
	}

	private static List<HttpMessageConverter<?>> adminConverters() {
		List<HttpMessageConverter<?>> converters = new ArrayList<>();
		converters.add(new ByteArrayHttpMessageConverter());
		converters.add(new StringHttpMessageConverter());
		converters.add(new MappingJackson2HttpMessageConverter(adminLikeMapper()));
		return converters;
	}

	private static List<HttpMessageConverter<?>> embeddedConverters() {
		AtomicReference<List<HttpMessageConverter<?>>> result = new AtomicReference<>();
		new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class))
				.withUserConfiguration(PmsJacksonConfig.class, PmsPropertyResolver.class).run(context -> {
					List<HttpMessageConverter<?>> converters = adminConverters();
					context.getBean("pmsJsonMessageConverterConfigurer", WebMvcConfigurer.class)
							.extendMessageConverters(converters);
					result.set(converters);
				});
		return result.get();
	}

	private static MockHttpServletRequest request(String uri) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
		request.addHeader("Accept", MediaType.APPLICATION_JSON_VALUE);
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		return request;
	}

	private static String write(List<HttpMessageConverter<?>> converters, MockHttpServletRequest request,
			String methodName) throws Exception {
		Method method = Endpoints.class.getMethod(methodName);
		Object value = method.invoke(new Endpoints());
		MockHttpServletResponse response = new MockHttpServletResponse();
		new RequestResponseBodyMethodProcessor(converters).handleReturnValue(value, new MethodParameter(method, -1),
				new ModelAndViewContainer(), new ServletWebRequest(request, response));
		return response.getContentAsString(StandardCharsets.UTF_8);
	}

	private static Object read(List<HttpMessageConverter<?>> converters, MockHttpServletRequest request, String body)
			throws Exception {
		request.setMethod("POST");
		request.setContentType(MediaType.APPLICATION_JSON_VALUE);
		request.setContent(body.getBytes(StandardCharsets.UTF_8));
		Method method = Endpoints.class.getMethod("accept", ApiKeyResponseDto.class);
		return new RequestResponseBodyMethodProcessor(converters).resolveArgument(new MethodParameter(method, 0),
				new ModelAndViewContainer(), new ServletWebRequest(request, new MockHttpServletResponse()), null);
	}

	@Test
	public void converterIsInsertedBeforeTheFirstJsonConverter() {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		assertEquals(4, converters.size());
		assertTrue(converters.get(1) instanceof StringHttpMessageConverter);
		assertTrue(converters.get(2) instanceof PmsJsonMessageConverter);
		assertEquals(List.of("/v1/partnermanager", "/v1/policymanager"),
				((PmsJsonMessageConverter) converters.get(2)).getPathPrefixes());
	}

	@Test
	public void converterIsAppendedWhenNoJsonConverter() {
		List<HttpMessageConverter<?>> converters = new ArrayList<>();
		converters.add(new StringHttpMessageConverter());
		PmsJsonMessageConverter converter = new PmsJsonMessageConverter(new ObjectMapper(), List.of("/p/"));
		PmsJsonMessageConverter.register(converters, converter);
		assertSame(converter, converters.get(1));
		assertEquals(List.of("/p"), converter.getPathPrefixes());
	}

	@Test
	public void pmsPathsAreWrittenWithTheStandaloneMapper() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		ObjectMapper reference = standaloneMapper(standalone);
		String expected = reference.writeValueAsString(sampleWrapper());
		assertEquals(expected, write(converters, request("/v1/partnermanager/partners/apikey"), "dto"));
		assertEquals(expected, write(converters, request("/v1/policymanager/policies"), "dto"));
		assertEquals(expected, write(converters, request("/v1/partnermanager"), "dto"));
	}

	@Test
	public void otherPathsKeepTheHostConverter() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		String admin = adminLikeMapper().writeValueAsString(sampleWrapper());
		assertEquals(admin, write(converters, request("/v1/admin/packetstatusupdate"), "dto"));
		assertEquals(admin, write(converters, request("/v1/partnermanagerx/partners"), "dto"));
		assertTrue(admin.contains("\"createdDateTime\":[2026,12,8,10,15,30,123000000]"));
	}

	@Test
	public void stringBodiesKeepTheStringConverterOnPmsPaths() throws Exception {
		assertEquals("plain", write(embeddedConverters(), request("/v1/partnermanager/text"), "text"));
	}

	@Test
	public void errorDispatchIsJudgedByTheOriginalUri() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		MockHttpServletRequest pmsError = request("/error");
		pmsError.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/v1/partnermanager/partners");
		assertEquals(standaloneMapper(standalone).writeValueAsString(sampleWrapper()),
				write(converters, pmsError, "dto"));
		MockHttpServletRequest adminError = request("/error");
		adminError.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/v1/admin/x");
		assertEquals(adminLikeMapper().writeValueAsString(sampleWrapper()), write(converters, adminError, "dto"));
	}

	@Test
	public void contextPathIsStripped() {
		PmsJsonMessageConverter converter = new PmsJsonMessageConverter(new ObjectMapper(),
				List.of("/v1/partnermanager"));
		MockHttpServletRequest request = request("/ctx/v1/partnermanager/partners");
		request.setContextPath("/ctx");
		assertTrue(converter.canWrite(Map.class, MediaType.APPLICATION_JSON));
		assertTrue(converter.canWrite(Map.class, Map.class, MediaType.APPLICATION_JSON));
		assertTrue(converter.canRead(Map.class, MediaType.APPLICATION_JSON));
		assertTrue(converter.canRead(Map.class, null, MediaType.APPLICATION_JSON));
	}

	@Test
	public void noRequestOrNoUriMeansNotPms() {
		PmsJsonMessageConverter converter = new PmsJsonMessageConverter(new ObjectMapper(),
				List.of("/v1/partnermanager"));
		assertFalse(converter.canWrite(Map.class, MediaType.APPLICATION_JSON));
		assertFalse(converter.canRead(Map.class, MediaType.APPLICATION_JSON));
		MockHttpServletRequest request = request("/v1/partnermanager");
		request.setRequestURI(null);
		assertFalse(converter.canWrite(Map.class, Map.class, MediaType.APPLICATION_JSON));
		assertFalse(converter.canRead(Map.class, null, MediaType.APPLICATION_JSON));
	}

	@Test
	public void pmsRequestBodiesAreReadWithTheStandaloneMapper() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		String json = "{\"partnerId\":\"p1\",\"createdDateTime\":\"2026-12-08T10:15:30.123\",\"unknownField\":1}";
		ApiKeyResponseDto body = (ApiKeyResponseDto) read(converters, request("/v1/partnermanager/x"), json);
		assertEquals(standaloneMapper(standalone).readValue(json, ApiKeyResponseDto.class), body);
		try {
			read(converters, request("/v1/admin/x"), json);
			fail("the admin-like mapper rejects the unknown field; the PMS converter must not have been used");
		} catch (HttpMessageNotReadableException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("unknownField"));
		}
	}
}
