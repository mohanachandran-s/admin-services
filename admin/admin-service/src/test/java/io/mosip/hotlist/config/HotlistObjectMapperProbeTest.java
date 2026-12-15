package io.mosip.hotlist.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.hotlist.config.HotlistJacksonConfig.HotlistJsonMessageConverter;
import io.mosip.hotlist.dto.HotlistRequestResponseDTO;
import io.mosip.kernel.core.http.RequestWrapper;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.mergedadmin.config.LocalDateLocalTimeConfig;
import jakarta.servlet.RequestDispatcher;

/**
 * HOTLIST-INTO-ADMIN C6 / OM-1 (user decision "Own mapper"): the probe of standalone hotlist's JSON against
 * admin-service's shared {@code @Primary} mapper, and the regression test of the {@code hotlistObjectMapper} that the
 * probe made necessary.
 * <p>
 * Standalone hotlist had no ObjectMapper of its own and no {@code spring.jackson} setting (its
 * {@code hotlist-default.properties} has none), so it used Boot's auto-configured {@code jackson2ObjectMapper}: the
 * reference here. The probe covers what DESIGN section 5 names: writing {@code responsetime} and
 * {@code expiryTimestamp}, and reading {@code requesttime} and {@code expiryTimestamp} with and without millis, with
 * {@code Z} and with an offset.
 */
@SuppressWarnings("removal")
class HotlistObjectMapperProbeTest {

	private static final LocalDateTime WITH_MILLIS = LocalDateTime.of(2026, 12, 8, 10, 15, 30, 123_000_000);

	private static final LocalDateTime WHOLE_SECOND = LocalDateTime.of(2026, 12, 8, 10, 15, 30);

	/** The {@code expiryTimestamp}/{@code requesttime} forms a client can send. */
	private static final List<String> READ_VARIANTS = List.of("2026-12-08T10:15:30.123Z", "2026-12-08T10:15:30Z",
			"2026-12-08T10:15:30.123", "2026-12-08T10:15:30", "2026-12-08T10:15:30.123+05:30");

	private static final TypeReference<RequestWrapper<HotlistRequestResponseDTO>> REQUEST = new TypeReference<>() {
	};

	/** Methods whose signatures drive the MVC body processor. */
	static class Endpoints {
		public ResponseWrapper<HotlistRequestResponseDTO> dto() {
			return response(WITH_MILLIS);
		}

		public void accept(@RequestBody RequestWrapper<HotlistRequestResponseDTO> body) {
			// signature only
		}
	}

	@AfterEach
	void resetRequest() {
		RequestContextHolder.resetRequestAttributes();
	}

	/** Standalone hotlist: Boot's Jackson 2 auto-configuration only. */
	private static ObjectMapper standaloneMapper() {
		AtomicReference<ObjectMapper> mapper = new AtomicReference<>();
		new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class))
				.run(context -> mapper.set((ObjectMapper) context.getBean("jackson2ObjectMapper")));
		return mapper.get();
	}

	/** admin-service's shared primary mapper. */
	private static ObjectMapper sharedMapper() {
		return new LocalDateLocalTimeConfig().serializingObjectMapper();
	}

	/** {@code hotlistObjectMapper} next to admin's primary mapper, as in admin-service. */
	private static ObjectMapper hotlistMapper() {
		AtomicReference<ObjectMapper> mapper = new AtomicReference<>();
		embedded().run(context -> mapper.set((ObjectMapper) context.getBean(HotlistJacksonConfig.HOTLIST_OBJECT_MAPPER)));
		return mapper.get();
	}

	private static ApplicationContextRunner embedded() {
		return new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class))
				.withUserConfiguration(HotlistJacksonConfig.class)
				.withBean("serializingObjectMapper", ObjectMapper.class, HotlistObjectMapperProbeTest::sharedMapper,
						definition -> definition.setPrimary(true));
	}

	private static ResponseWrapper<HotlistRequestResponseDTO> response(LocalDateTime time) {
		HotlistRequestResponseDTO dto = new HotlistRequestResponseDTO();
		dto.setId("1234567890");
		dto.setIdType("UIN");
		dto.setStatus("BLOCKED");
		dto.setExpiryTimestamp(time);
		ResponseWrapper<HotlistRequestResponseDTO> wrapper = new ResponseWrapper<>();
		wrapper.setId("mosip.hotlist.block");
		wrapper.setVersion("1.0");
		wrapper.setResponsetime(time);
		wrapper.setResponse(dto);
		return wrapper;
	}

	private static String request(String time) {
		return "{\"id\":\"mosip.hotlist.block\",\"version\":\"1.0\",\"requesttime\":\"" + time
				+ "\",\"request\":{\"id\":\"1234567890\",\"idType\":\"UIN\",\"expiryTimestamp\":\"" + time + "\"}}";
	}

	/** What a mapper makes of a request: the two times, or the failure. */
	private static String outcome(ObjectMapper mapper, String time) {
		try {
			RequestWrapper<HotlistRequestResponseDTO> read = mapper.readValue(request(time), REQUEST);
			return read.getRequesttime() + "|" + read.getRequest().getExpiryTimestamp();
		} catch (JsonMappingException e) {
			return "rejected";
		} catch (Exception e) {
			return "error " + e.getClass().getName();
		}
	}

	// the probe ---------------------------------------------------------------------------------------------------

	@Test
	void sharedMapperWritesExpiryTimestampUnlikeStandalone() throws Exception {
		ObjectMapper standalone = standaloneMapper();
		ObjectMapper shared = sharedMapper();
		String standaloneBody = standalone.writeValueAsString(response(WITH_MILLIS));
		String sharedBody = shared.writeValueAsString(response(WITH_MILLIS));
		// responsetime carries kernel-core's @JsonFormat: the same with either mapper
		assertTrue(standaloneBody.contains("\"responsetime\":\"2026-12-08T10:15:30.123Z\""), standaloneBody);
		assertTrue(sharedBody.contains("\"responsetime\":\"2026-12-08T10:15:30.123Z\""), sharedBody);
		// expiryTimestamp has no @JsonFormat: the mapper decides
		assertTrue(standaloneBody.contains("\"expiryTimestamp\":\"2026-12-08T10:15:30.123\""), standaloneBody);
		assertTrue(sharedBody.contains("\"expiryTimestamp\":\"2026-12-08T10:15:30.123Z\""), sharedBody);
		assertTrue(standalone.writeValueAsString(response(WHOLE_SECOND).getResponse())
				.contains("\"expiryTimestamp\":\"2026-12-08T10:15:30\""));
		assertTrue(shared.writeValueAsString(response(WHOLE_SECOND).getResponse())
				.contains("\"expiryTimestamp\":\"2026-12-08T10:15:30.000Z\""));
		assertNotEquals(standaloneBody, sharedBody);
	}

	@Test
	void sharedMapperRejectsRequestsThatStandaloneAccepts() {
		ObjectMapper standalone = standaloneMapper();
		ObjectMapper shared = sharedMapper();
		assertEquals("2026-12-08T10:15:30.123|2026-12-08T10:15:30.123", outcome(standalone, READ_VARIANTS.get(0)));
		assertEquals("2026-12-08T10:15:30|2026-12-08T10:15:30", outcome(standalone, READ_VARIANTS.get(1)));
		assertEquals("2026-12-08T10:15:30.123|2026-12-08T10:15:30.123", outcome(standalone, READ_VARIANTS.get(2)));
		assertEquals("2026-12-08T10:15:30|2026-12-08T10:15:30", outcome(standalone, READ_VARIANTS.get(3)));
		assertEquals("rejected", outcome(standalone, READ_VARIANTS.get(4)));

		assertEquals("2026-12-08T10:15:30.123|2026-12-08T10:15:30.123", outcome(shared, READ_VARIANTS.get(0)));
		for (String time : READ_VARIANTS.subList(1, READ_VARIANTS.size())) {
			assertEquals("rejected", outcome(shared, time), time);
		}
	}

	// the regression test of hotlistObjectMapper ------------------------------------------------------------------

	@Test
	void hotlistMapperWritesLikeStandalone() throws Exception {
		ObjectMapper standalone = standaloneMapper();
		ObjectMapper hotlist = hotlistMapper();
		for (LocalDateTime time : List.of(WITH_MILLIS, WHOLE_SECOND)) {
			assertEquals(standalone.writeValueAsString(response(time)), hotlist.writeValueAsString(response(time)));
		}
		assertEquals(standalone.getSerializationConfig().getSerializationFeatures(),
				hotlist.getSerializationConfig().getSerializationFeatures());
		assertEquals(standalone.getDeserializationConfig().getDeserializationFeatures(),
				hotlist.getDeserializationConfig().getDeserializationFeatures());
		assertEquals(standalone.getRegisteredModuleIds(), hotlist.getRegisteredModuleIds());
	}

	@Test
	void hotlistMapperReadsLikeStandalone() {
		ObjectMapper standalone = standaloneMapper();
		ObjectMapper hotlist = hotlistMapper();
		for (String time : READ_VARIANTS) {
			assertEquals(outcome(standalone, time), outcome(hotlist, time), time);
		}
	}

	@Test
	void hotlistMapperConvertsEntitiesWithoutTruncation() {
		// HotlistServiceImpl copies Hotlist to HotlistHistory with convertValue: standalone kept the nanos
		Map<String, Object> value = Map.of("time", LocalDateTime.of(2026, 12, 8, 10, 15, 30, 123_456_789));
		assertEquals(standaloneMapper().convertValue(value, Map.class), hotlistMapper().convertValue(value, Map.class));
	}

	@Test
	void hotlistBeansAreNeverPickedByTypeAndLeaveTheSharedMapperAlone() {
		embedded().run(context -> {
			assertSame(context.getBean("serializingObjectMapper"), context.getBean(ObjectMapper.class));
			assertNotSame(context.getBean("serializingObjectMapper"),
					context.getBean(HotlistJacksonConfig.HOTLIST_OBJECT_MAPPER));
			for (String name : List.of(HotlistJacksonConfig.HOTLIST_OBJECT_MAPPER,
					HotlistJacksonConfig.HOTLIST_JSON_MESSAGE_CONVERTER)) {
				assertFalse(((AbstractBeanDefinition) context.getBeanFactory().getBeanDefinition(name))
						.isDefaultCandidate(), name);
			}
		});
	}

	@Test
	void hotlistJacksonConfigComesOnlyFromTheModuleImport() {
		assertTrue(Arrays.asList(HotlistModuleImportConfig.class.getAnnotation(Import.class).value())
				.contains(HotlistJacksonConfig.class));
		assertTrue(HotlistModuleScanFilter.isMergedWiring(HotlistJacksonConfig.class.getName()));
		assertTrue(HotlistModuleScanFilter.isMergedWiring(HotlistJsonMessageConverter.class.getName()));
	}

	// the converter -----------------------------------------------------------------------------------------------

	private static List<HttpMessageConverter<?>> embeddedConverters() {
		AtomicReference<List<HttpMessageConverter<?>>> result = new AtomicReference<>();
		embedded().run(context -> {
			List<HttpMessageConverter<?>> converters = new ArrayList<>();
			converters.add(new ByteArrayHttpMessageConverter());
			converters.add(new StringHttpMessageConverter());
			converters.add(new MappingJackson2HttpMessageConverter(sharedMapper()));
			context.getBean("hotlistJsonMessageConverterConfigurer", WebMvcConfigurer.class)
					.extendMessageConverters(converters);
			result.set(converters);
		});
		return result.get();
	}

	private static MockHttpServletRequest current(String uri) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
		request.addHeader("Accept", MediaType.APPLICATION_JSON_VALUE);
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		return request;
	}

	private static String write(List<HttpMessageConverter<?>> converters, MockHttpServletRequest request)
			throws Exception {
		Method method = Endpoints.class.getMethod("dto");
		MockHttpServletResponse response = new MockHttpServletResponse();
		new RequestResponseBodyMethodProcessor(converters).handleReturnValue(new Endpoints().dto(),
				new MethodParameter(method, -1), new ModelAndViewContainer(), new ServletWebRequest(request, response));
		return response.getContentAsString(StandardCharsets.UTF_8);
	}

	@SuppressWarnings("unchecked")
	private static RequestWrapper<HotlistRequestResponseDTO> read(List<HttpMessageConverter<?>> converters,
			MockHttpServletRequest request, String body) throws Exception {
		request.setMethod("POST");
		request.setContentType(MediaType.APPLICATION_JSON_VALUE);
		request.setContent(body.getBytes(StandardCharsets.UTF_8));
		Method method = Endpoints.class.getMethod("accept", RequestWrapper.class);
		return (RequestWrapper<HotlistRequestResponseDTO>) new RequestResponseBodyMethodProcessor(converters)
				.resolveArgument(new MethodParameter(method, 0), new ModelAndViewContainer(),
						new ServletWebRequest(request, new MockHttpServletResponse()), null);
	}

	@Test
	void converterIsInsertedBeforeTheFirstJsonConverter() {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		assertEquals(4, converters.size());
		assertTrue(converters.get(2) instanceof HotlistJsonMessageConverter);
		assertEquals(HotlistServiceModuleConfig.HOTLIST_PREFIX,
				((HotlistJsonMessageConverter) converters.get(2)).getPathPrefix());
	}

	@Test
	void hotlistPathsAreWrittenAndReadWithTheStandaloneMapper() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		ObjectMapper standalone = standaloneMapper();
		assertEquals(standalone.writeValueAsString(response(WITH_MILLIS)),
				write(converters, current("/v1/hotlist/status/UIN/1")));
		assertEquals(WHOLE_SECOND,
				read(converters, current("/v1/hotlist/block"), request("2026-12-08T10:15:30")).getRequest()
						.getExpiryTimestamp());
	}

	@Test
	void otherPathsKeepTheSharedMapper() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		String shared = sharedMapper().writeValueAsString(response(WITH_MILLIS));
		assertEquals(shared, write(converters, current("/v1/admin/x")));
		assertEquals(shared, write(converters, current("/v1/hotlistx/status")));
		MockHttpServletRequest adminError = current("/error");
		adminError.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/v1/masterdata/x");
		assertEquals(shared, write(converters, adminError));
		assertThrows(Exception.class,
				() -> read(converters, current("/v1/masterdata/x"), request("2026-12-08T10:15:30")));
	}

	@Test
	void errorDispatchAndContextPathAreJudgedByTheHotlistPath() throws Exception {
		List<HttpMessageConverter<?>> converters = embeddedConverters();
		MockHttpServletRequest hotlistError = current("/error");
		hotlistError.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/v1/hotlist/block");
		assertEquals(standaloneMapper().writeValueAsString(response(WITH_MILLIS)), write(converters, hotlistError));

		HotlistJsonMessageConverter converter = new HotlistJsonMessageConverter(new ObjectMapper(), "/v1/hotlist/");
		assertEquals("/v1/hotlist", converter.getPathPrefix());
		MockHttpServletRequest withContext = current("/ctx/v1/hotlist");
		withContext.setContextPath("/ctx");
		assertTrue(converter.canWrite(Map.class, MediaType.APPLICATION_JSON));
		assertTrue(converter.canRead(Map.class, null, MediaType.APPLICATION_JSON));
		MockHttpServletRequest noUri = current("/v1/hotlist");
		noUri.setRequestURI(null);
		assertFalse(converter.canWrite(Map.class, Map.class, MediaType.APPLICATION_JSON));
		RequestContextHolder.resetRequestAttributes();
		assertFalse(converter.canRead(Map.class, MediaType.APPLICATION_JSON));
	}

	@Test
	void converterIsAppendedWhenNoJsonConverter() {
		List<HttpMessageConverter<?>> converters = new ArrayList<>(List.of(new StringHttpMessageConverter()));
		HotlistJsonMessageConverter converter = new HotlistJsonMessageConverter(new ObjectMapper(), "/v1/hotlist");
		HotlistJsonMessageConverter.register(converters, converter);
		assertSame(converter, converters.get(1));
	}
}
