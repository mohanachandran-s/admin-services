package io.mosip.hotlist.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.ModelAndView;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * IR1-2: {@link HotlistNoHandlerExceptionResolver} answers a wrong method or an unsupported content type under the
 * hotlist prefix with standalone hotlist's {@code ADM-HTL-004} and HTTP 200, and leaves every other request to the
 * resolvers after it ({@code null}). The answers over HTTP: {@code HotlistNoHandlerAnswerContextTest}.
 */
class HotlistNoHandlerExceptionResolverTest {

	private static final String PREFIX = "/v1/hotlist";

	private final HotlistExceptionHandler advice = new HotlistExceptionHandler();

	/** As the hotlist mapper is built ({@code HotlistJacksonConfig}): Jackson 2 with the Java time module. */
	@SuppressWarnings("removal")
	private static ObjectMapper mapper() {
		return Jackson2ObjectMapperBuilder.json().build();
	}

	private HotlistNoHandlerExceptionResolver resolver(HotlistExceptionHandler handler, ObjectMapper mapper) {
		@SuppressWarnings("unchecked")
		ObjectProvider<HotlistExceptionHandler> provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(handler);
		return new HotlistNoHandlerExceptionResolver(provider, mapper, PREFIX);
	}

	private static HttpRequestMethodNotSupportedException wrongMethod() {
		return new HttpRequestMethodNotSupportedException("GET", List.of("POST"));
	}

	private static HttpMediaTypeNotSupportedException wrongContentType() {
		return new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON),
				HttpMethod.POST);
	}

	@Test
	void runsBeforeSpringMvcsResolvers() {
		assertTrue(resolver(advice, mapper()).getOrder() < 0);
	}

	@Test
	void wrongMethodUnderTheHotlistPrefixGetsAdmHtl004WithStatus200() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		ModelAndView view = resolver(advice, mapper())
				.resolveException(new MockHttpServletRequest("GET", "/v1/hotlist/block"), response, null, wrongMethod());
		assertNotNull(view);
		assertTrue(view.isEmpty());
		assertEquals(200, response.getStatus());
		assertEquals(MediaType.APPLICATION_JSON_VALUE, response.getContentType());
		assertEquals("ADM-HTL-004",
				new ObjectMapper().readTree(response.getContentAsString()).path("errors").path(0).path("errorCode").asText());
	}

	@Test
	void unsupportedContentTypeUnderTheHotlistPrefixGetsAdmHtl004WithStatus200() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		ModelAndView view = resolver(advice, mapper()).resolveException(
				new MockHttpServletRequest("POST", "/v1/hotlist/unblock"), response, null, wrongContentType());
		assertNotNull(view);
		assertEquals(200, response.getStatus());
		assertEquals("Invalid Request",
				new ObjectMapper().readTree(response.getContentAsString()).path("errors").path(0).path("message").asText());
	}

	@Test
	void otherPathsAndPrefixLookalikesAreLeftAlone() {
		HotlistNoHandlerExceptionResolver resolver = resolver(advice, mapper());
		for (String path : List.of("/v1/hotlistx/block", "/v1/hotlist", "/v1/policymanager/policies",
				"/v1/admin/lostRid/details/1", "/v1/masterdata/title")) {
			MockHttpServletResponse response = new MockHttpServletResponse();
			assertNull(resolver.resolveException(new MockHttpServletRequest("DELETE", path), response, null,
					wrongMethod()), path);
			assertEquals(0, response.getContentLength(), path);
		}
	}

	@Test
	void aKnownHandlerAnotherExceptionACommittedResponseOrNoHotlistAdviceAreLeftAlone() {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/hotlist/block");
		assertNull(resolver(advice, mapper()).resolveException(request, new MockHttpServletResponse(),
				new Object(), wrongMethod()));
		assertNull(resolver(advice, mapper()).resolveException(request, new MockHttpServletResponse(), null,
				new IllegalStateException("not a lookup failure")));
		MockHttpServletResponse committed = new MockHttpServletResponse();
		committed.setCommitted(true);
		assertNull(resolver(advice, mapper()).resolveException(request, committed, null, wrongMethod()));
		assertNull(resolver(null, mapper()).resolveException(request, new MockHttpServletResponse(), null,
				wrongMethod()));
	}

	@Test
	void aNullAnswerFromTheAdviceIsLeftToTheNextResolver() {
		HotlistExceptionHandler silent = mock(HotlistExceptionHandler.class);
		assertNull(resolver(silent, mapper()).resolveException(
				new MockHttpServletRequest("GET", "/v1/hotlist/block"), new MockHttpServletResponse(), null,
				wrongMethod()));
	}

	@Test
	void aWriteFailureIsRethrown() throws Exception {
		ObjectMapper failing = mock(ObjectMapper.class);
		doThrow(new IOException("closed")).when(failing).writeValue(any(OutputStream.class), any());
		HotlistNoHandlerExceptionResolver resolver = resolver(advice, failing);
		assertThrows(UncheckedIOException.class,
				() -> resolver.resolveException(new MockHttpServletRequest("GET", "/v1/hotlist/block"),
						new MockHttpServletResponse(), null, wrongMethod()));
	}
}
