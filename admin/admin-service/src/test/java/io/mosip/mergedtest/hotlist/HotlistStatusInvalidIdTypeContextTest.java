package io.mosip.mergedtest.hotlist;

import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.HOTLIST_CLIENT;
import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.as;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HOTLIST-INTO-ADMIN batch G, defect {@code hotlist_invalid_idtype_npe}: a status request whose path variables fail
 * hotlist's validation (an id type that is not allowed, a blank id) answers with the whole hotlist error envelope,
 * HTTP 200, as standalone hotlist's {@code handleExceptionInternal} did, and the request does not end in a
 * {@code NullPointerException} from the {@code MethodArgumentNotValidException} the controller raises.
 * <p>
 * JUnit 4 like its base class {@link HotlistContextTestSupport}, so it runs in the same cached context.
 */
public class HotlistStatusInvalidIdTypeContextTest extends HotlistContextTestSupport {

	@Autowired
	private MockMvc mockMvc;

	@Test
	public void idTypeNotAllowedIsAdmHtl003WithStatus200() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/NOT_AN_ID_TYPE/1234567890")
				.with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN")))).andExpect(status().isOk())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-003"))
				.andExpect(jsonPath("$.errors[0].message").value("Input IdType not allowed to hotlist"))
				.andExpect(jsonPath("$.response").doesNotExist());
	}

	@Test
	public void blankIdIsAdmHtl002WithStatus200() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/ ").with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-002"));
	}
}
