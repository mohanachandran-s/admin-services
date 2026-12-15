package io.mosip.mergedtest.hotlist;

import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.ADMIN_CLIENT;
import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.HOTLIST_CLIENT;
import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.as;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HOTLIST-INTO-ADMIN batch E, PMS off (DESIGN sections 4b, 5 and 7): with the hotlist advice scoped to
 * {@code io.mosip.hotlist}, a role failure on a hotlist endpoint keeps hotlist's ADM-HTL-012 with HTTP 200 (C2), admin
 * and masterdata keep their own error bodies, block requests are read and written with standalone hotlist's JSON
 * (OM-1), and health and the API docs answer without a token (N1).
 * <p>
 * The auth adapter's own advice is not in the test contexts; {@code HotlistAdviceOrderTest} covers its place.
 * JUnit 4 like its base class {@link HotlistContextTestSupport}, so it runs in the same cached context.
 */
public class HotlistErrorAndNoAuthContextTest extends HotlistContextTestSupport {

	private static final String NOT_HOTLIST = "ADM-HTL";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ConfigurableEnvironment environment;

	/*
	 * This context leaves out the auth adapter, so the role failure reaches hotlist's own handler: ADM-HTL-012 with
	 * HTTP 200. The real application answers KER-ATH-403 with HTTP 403 (the adapter's advice), as standalone hotlist
	 * did; the API test rig checks that (TC_Hotlist_NoRole_01/02).
	 */
	@Test
	public void roleFailureOnHotlistIsAdmHtl012WithStatus200() throws Exception {
		mockMvc.perform(get("/v1/hotlist/status/UIN/1234567890").with(authentication(as(HOTLIST_CLIENT, "INDIVIDUAL"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-012"));
	}

	@Test
	public void unknownHotlistPathKeepsAdmHtl004() throws Exception {
		mockMvc.perform(get("/v1/hotlist/no-such-path").with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-004"));
	}

	@Test
	public void adminAndMasterdataKeepTheirOwnErrorBodies() throws Exception {
		mockMvc.perform(get("/v1/masterdata/packetrejectionreasons/NOSUCHCATEGORY/eng")
				.with(authentication(as(ADMIN_CLIENT, "GLOBAL_ADMIN")))).andExpect(status().isOk())
				.andExpect(jsonPath("$.errors[0].errorCode", startsWith("KER-MSD-")));
		mockMvc.perform(get("/v1/admin/bulkupload/transcation/no-such-transaction")
				.with(authentication(as(ADMIN_CLIENT, "GLOBAL_ADMIN"))))
				.andExpect(jsonPath("$.errors[0].errorCode").value("ADMN-BLK-TRNSCTNS-001"));
		for (String path : List.of("/v1/masterdata/no-such-path", "/v1/admin/no-such-path")) {
			mockMvc.perform(get(path).with(authentication(as(ADMIN_CLIENT, "GLOBAL_ADMIN"))))
					.andExpect(status().isInternalServerError())
					.andExpect(jsonPath("$.errors[0].errorCode").value("KER-MSD-500"));
		}
		// wrong method on a mapped masterdata path: Spring's 405, not hotlist's catch-all
		mockMvc.perform(put("/v1/masterdata/devices/1000").contentType(MediaType.APPLICATION_JSON)
				.with(authentication(as(ADMIN_CLIENT, "GLOBAL_ADMIN")))).andExpect(status().isMethodNotAllowed())
				.andExpect(content().string(not(org.hamcrest.Matchers.containsString(NOT_HOTLIST))));
		// a masterdata role failure is not answered by hotlist
		mockMvc.perform(get("/v1/masterdata/packetrejectionreasons/MNA/eng")
				.with(authentication(as(ADMIN_CLIENT, "INDIVIDUAL"))))
				.andExpect(content().string(not(org.hamcrest.Matchers.containsString(NOT_HOTLIST))));
	}

	@Test
	public void blockRequestsAreReadAndWrittenWithStandaloneHotlistsJson() throws Exception {
		String id = "E" + System.nanoTime();
		String body = "{\"id\":\"mosip.hotlist.block\",\"version\":\"1.0\",\"requesttime\":\"2026-12-08T10:15:30\","
				+ "\"request\":{\"id\":\"" + id + "\",\"idType\":\"UIN\",\"expiryTimestamp\":\"2099-12-08T10:15:30\"}}";
		mockMvc.perform(post("/v1/hotlist/block").contentType(MediaType.APPLICATION_JSON).content(body)
				.with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN")))).andExpect(status().isOk())
				.andExpect(jsonPath("$.errors").isEmpty()).andExpect(jsonPath("$.response.status").value("BLOCKED"))
				// standalone hotlist's form (Boot's mapper), not admin's yyyy-MM-dd'T'HH:mm:ss.SSS'Z'
				.andExpect(jsonPath("$.response.expiryTimestamp").value("2099-12-08T10:15:30"))
				.andExpect(jsonPath("$.responsetime", org.hamcrest.Matchers.endsWith("Z")));
	}

	@Test
	public void pastExpiryIsStillHotlistsValidationError() throws Exception {
		mockMvc.perform(post("/v1/hotlist/block").contentType(MediaType.APPLICATION_JSON)
				.content(block("E-past", "2000-01-01T00:00:00")).with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN"))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-002"));
	}

	@Test
	public void expiryWithAnOffsetIsRejectedAsByTheStandaloneMapper() throws Exception {
		// Boot's mapper (standalone hotlist's) does not read an offset either (HotlistObjectMapperProbeTest); observed
		// answer: hotlist's INVALID_REQUEST, HTTP 200
		mockMvc.perform(post("/v1/hotlist/block").contentType(MediaType.APPLICATION_JSON)
				.content(block("E-offset", "2099-01-01T00:00:00+05:30"))
				.with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN")))).andExpect(status().isOk())
				.andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-004"));
	}

	private static String block(String id, String expiry) {
		return "{\"id\":\"mosip.hotlist.block\",\"version\":\"1.0\",\"requesttime\":\"2026-12-08T10:15:30.000Z\","
				+ "\"request\":{\"id\":\"" + id + "\",\"idType\":\"UIN\",\"expiryTimestamp\":\"" + expiry + "\"}}";
	}

	@Test
	public void healthAndApiDocsAnswerWithoutAToken() throws Exception {
		List<String> noAuth = Binder.get(environment).bind("mosip.global.end-points", Bindable.listOf(String.class))
				.orElse(List.of());
		for (String path : List.of("/v1/hotlist/actuator/**", "/v1/hotlist/v3/api-docs", "/v1/hotlist/v3/api-docs/**",
				"/v1/hotlist/swagger-ui.html")) {
			assertTrue(path + " in " + noAuth, noAuth.contains(path));
		}
		// what the hotlist aliases forward to (FullApplicationContextWithHotlistTest), with no token
		mockMvc.perform(get("/v1/admin/actuator/health")).andExpect(status().isOk());
		mockMvc.perform(get("/v1/admin/v3/api-docs/hotlist")).andExpect(status().isOk())
				.andExpect(jsonPath("$.paths['/v1/hotlist/block']").exists());
	}
}
