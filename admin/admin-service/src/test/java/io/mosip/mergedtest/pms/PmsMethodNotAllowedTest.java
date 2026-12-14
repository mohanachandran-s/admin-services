package io.mosip.mergedtest.pms;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.context.WebApplicationContext;

import io.mosip.pms.config.PmsMethodNotAllowedAdvice;

/**
 * PMS-INTO-ADMIN M4, risk R-405 (DESIGN section 9, r405_plan): in admin-service with partner management embedded
 * (the context of {@link FullApplicationContextWithPmsTest}), a wrong method (405) or an unsupported content
 * type (415) on a PMS endpoint still gets a body with {@code $.status}, as standalone PMS answers
 * ({@code MergedServiceErrorResponseTest}: the same four requests), on both PMS prefixes. A wrong method on an
 * admin path keeps the answer it had before (Spring's 405, no body).
 * <p>
 * R-415 (decision r415_pms_scoped_handler): a 415 raised while the handler is looked up (a {@code consumes}
 * mapping of ClientManagementController) gets the same problem detail; admin and masterdata 415s keep theirs.
 * </p>
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
public class PmsMethodNotAllowedTest {

	@Autowired
	private ConfigurableApplicationContext context;

	private MockMvc mockMvc;

	@Before
	public void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
	}

	@Test
	public void methodNotAllowedOnPolicyPrefix() throws Exception {
		mockMvc.perform(delete("/v1/policymanager/policies/group/all"))
				.andExpect(status().isMethodNotAllowed())
				.andExpect(jsonPath("$.status").value(405));
	}

	@Test
	public void methodNotAllowedOnPartnerPrefix() throws Exception {
		mockMvc.perform(delete("/v1/partnermanager/notifications"))
				.andExpect(status().isMethodNotAllowed())
				.andExpect(jsonPath("$.status").value(405));
	}

	/** An encoded PMS prefix is routed to PMS, so it gets PMS's 405 problem detail as standalone PMS gave it. */
	@Test
	public void methodNotAllowedOnEncodedPolicyPrefix() throws Exception {
		mockMvc.perform(delete(java.net.URI.create("/v1/%70olicymanager/policies/group/all")))
				.andExpect(status().isMethodNotAllowed())
				.andExpect(jsonPath("$.status").value(405));
	}

	@Test
	public void methodNotAllowedOnAdminPathKeepsTheDefault() throws Exception {
		mockMvc.perform(delete("/v1/admin/lostRid/details/10001100010000120250101000000"))
				.andExpect(status().isMethodNotAllowed())
				.andExpect(content().string(""));
	}

	@Test
	public void unsupportedMediaTypeOnPolicyPrefix() throws Exception {
		mockMvc.perform(post("/v1/policymanager/policies/group/new").contentType(MediaType.TEXT_PLAIN)
				.content("not json"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.status").value(415));
	}

	@Test
	public void unsupportedMediaTypeOnPartnerPrefix() throws Exception {
		mockMvc.perform(post("/v1/partnermanager/partners/v2").contentType(MediaType.TEXT_PLAIN)
				.content("not json"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.status").value(415));
	}

	@Test
	public void unsupportedMediaTypeOnConsumesMappingPartnerPrefix() throws Exception {
		mockMvc.perform(post("/v1/partnermanager/oauth/client").contentType(MediaType.TEXT_PLAIN)
				.content("not json"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.status").value(415));
	}

	@Test
	public void unsupportedMediaTypeOnConsumesMappingOidcClientsPartnerPrefix() throws Exception {
		mockMvc.perform(post("/v1/partnermanager/oidc-clients").contentType(MediaType.TEXT_PLAIN)
				.content("not json"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.status").value(415));
	}

	/**
	 * No policy controller declares {@code consumes}, so a lookup-time 415 cannot be produced over HTTP under the
	 * policy prefix; the advice is called directly with such a request.
	 */
	@Test
	public void unsupportedMediaTypeLookupOnPolicyPrefixAnswersWithProblemDetail() throws Exception {
		PmsMethodNotAllowedAdvice advice = context.getBean(PmsMethodNotAllowedAdvice.class);
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/policymanager/policies/group/new");
		HttpMediaTypeNotSupportedException exception = new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN,
				List.of(MediaType.APPLICATION_JSON), HttpMethod.POST);
		ResponseEntity<Object> response = advice.handleMediaTypeNotSupported(request, exception);
		assertEquals(415, response.getStatusCode().value());
		assertTrue(response.getBody() instanceof ProblemDetail);
		assertEquals(415, ((ProblemDetail) response.getBody()).getStatus());
	}

	@Test(expected = HttpMediaTypeNotSupportedException.class)
	public void unsupportedMediaTypeOutsidePmsPrefixesIsRethrown() throws Exception {
		PmsMethodNotAllowedAdvice advice = context.getBean(PmsMethodNotAllowedAdvice.class);
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/policymanagerx/policies");
		advice.handleMediaTypeNotSupported(request, new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN,
				List.of(MediaType.APPLICATION_JSON), HttpMethod.POST));
	}

	@Test
	public void unsupportedMediaTypeOnAdminConsumesMappingKeepsTheDefault() throws Exception {
		mockMvc.perform(post("/v1/admin/bulkupload").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(content().string(""));
	}

	@Test
	public void unsupportedMediaTypeOnMasterdataKeepsItsAdvice() throws Exception {
		mockMvc.perform(post("/v1/masterdata/title").contentType(MediaType.TEXT_PLAIN).content("not json"))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.errors[0].errorCode").value("KER-MSD-500"))
				.andExpect(jsonPath("$.status").doesNotExist());
	}
}
