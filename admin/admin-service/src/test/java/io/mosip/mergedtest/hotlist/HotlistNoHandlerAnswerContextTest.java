package io.mosip.mergedtest.hotlist;

import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.HOTLIST_CLIENT;
import static io.mosip.mergedtest.hotlist.HotlistTestPrincipals.as;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.reactive.function.client.WebClient;

import io.mosip.hotlist.config.HotlistModuleImportConfig;
import io.mosip.hotlist.event.HotlistEventHandler;
import io.mosip.hotlist.helper.AuditHelper;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.core.websub.spi.PublisherClient;
import io.mosip.mergedtest.pms.FullApplicationContextWithPmsTest;
import io.mosip.pms.config.PmsModuleImportConfig;

/**
 * HOTLIST-INTO-ADMIN, implementation review 1 (IR1-2): a request Spring rejects while it looks up the handler - a
 * wrong method ({@code GET /v1/hotlist/block}) or a content type a hotlist {@code consumes} mapping does not accept
 * ({@code text/plain} on {@code POST /v1/hotlist/block} and {@code /unblock}) - gets the answer standalone hotlist gave:
 * its unscoped advice turned the {@code ServletException} into {@code ADM-HTL-004} ("Invalid Request") with HTTP 200.
 * With PMS off and with PMS on; with PMS on, the PMS, admin and masterdata answers to the same kind of request stay
 * as {@code PmsMethodNotAllowedTest} pins them.
 * <p>
 * Both contexts repeat the configuration of {@link HotlistContextTestSupport} and
 * {@link FullApplicationContextWithHotlistAndPmsTest} (same application class, properties and mocks), so they reuse
 * the cached contexts of those tests. Jupiter; the JUnit 4 base class is not extended.
 */
class HotlistNoHandlerAnswerContextTest {

	private static final String BLOCK = "/v1/hotlist/block";

	private static final String UNBLOCK = "/v1/hotlist/unblock";

	private static final String BODY = "{\"id\":\"mosip.hotlist.block\",\"version\":\"1.0\",\"requesttime\":\"2026-12-15T10:15:30.000Z\","
			+ "\"request\":{\"id\":\"1234567890\",\"idType\":\"UIN\"}}";

	/** The standalone answer: hotlist's INVALID_REQUEST in the response envelope, HTTP 200. */
	private static void expectStandaloneInvalidRequest(ResultActions result) throws Exception {
		result.andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].errorCode").value("ADM-HTL-004"))
				.andExpect(jsonPath("$.errors[0].message").value("Invalid Request"))
				.andExpect(jsonPath("$.response").doesNotExist());
	}

	private static void hotlistRequestsWithoutAHandler(MockMvc mockMvc) throws Exception {
		expectStandaloneInvalidRequest(
				mockMvc.perform(get(BLOCK).with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN")))));
		expectStandaloneInvalidRequest(mockMvc.perform(post(BLOCK).contentType(MediaType.TEXT_PLAIN).content(BODY)
				.with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN")))));
		expectStandaloneInvalidRequest(mockMvc.perform(post(UNBLOCK).contentType(MediaType.TEXT_PLAIN).content(BODY)
				.with(authentication(as(HOTLIST_CLIENT, "HOTLIST_ADMIN")))));
	}

	/** PMS off: the context of {@link HotlistContextTestSupport}. */
	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(classes = HotlistContextTestSupport.FullApplication.class, properties = {
			HotlistModuleImportConfig.ENABLED_PROPERTY + "=true",
			"mosip.hotlist.datasource.driverClassName=org.h2.Driver",
			"mosip.hotlist.datasource.url=jdbc:h2:mem:hotlist;DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:hotlist-schema.sql'",
			"mosip.hotlist.datasource.username=sa", "mosip.hotlist.datasource.password=",
			"mosip.hotlist.topic-to-publish=MOSIP_HOTLIST", "mosip.hotlist.crypto.app-id=ADMIN_SERVICES",
			"mosip.hotlist.crypto.ref-id=hotlist_service", "mosip.hotlist.allowedIdTypes=UIN,VID",
			"mosip.hotlist.cleanup-schedule.init-delay=24", "mosip.hotlist.cleanup-schedule.fixed-rate=24",
			"mosip.role.admin.hotlist.postHotlistBlock=HOTLIST_ADMIN",
			"mosip.role.admin.hotlist.getHotlistStatus=HOTLIST_ADMIN",
			"mosip.role.admin.hotlist.postHotlistUnblock=HOTLIST_ADMIN" })
	@AutoConfigureMockMvc
	class PmsOff {

		@MockitoBean
		io.mosip.admin.packetstatusupdater.util.AuditUtil adminAuditUtil;

		@MockitoBean
		io.mosip.masterdata.utils.AuditUtil masterdataAuditUtil;

		@MockitoBean
		PublisherClient<String, EventModel, HttpHeaders> publisher;

		@MockitoBean
		WebClient webClient;

		@MockitoBean
		AuditHelper auditHelper;

		@MockitoBean
		HotlistEventHandler eventHandler;

		@Autowired
		private MockMvc mockMvc;

		@Test
		void wrongMethodAndUnsupportedContentTypeGetHotlistsInvalidRequest() throws Exception {
			hotlistRequestsWithoutAHandler(mockMvc);
		}

		@Test
		void wrongMethodOnAMasterdataPathKeepsSpringsAnswer() throws Exception {
			// as HotlistErrorAndNoAuthContextTest: Spring's 405, not hotlist's answer
			mockMvc.perform(put("/v1/masterdata/devices/1000").contentType(MediaType.APPLICATION_JSON)
					.with(authentication(as(HotlistTestPrincipals.ADMIN_CLIENT, "GLOBAL_ADMIN"))))
					.andExpect(status().isMethodNotAllowed())
					.andExpect(content().string(not(containsString("ADM-HTL"))));
		}
	}

	/** PMS on: the context of {@link FullApplicationContextWithHotlistAndPmsTest}. */
	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(classes = FullApplicationContextWithHotlistAndPmsTest.FullApplication.class, properties = {
			PmsModuleImportConfig.ENABLED_PROPERTY + "=true", HotlistModuleImportConfig.ENABLED_PROPERTY + "=true",
			"mosip.hotlist.datasource.driverClassName=org.h2.Driver",
			"mosip.hotlist.datasource.url=jdbc:h2:mem:hotlistpms;DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:hotlist-schema.sql'",
			"mosip.hotlist.datasource.username=sa", "mosip.hotlist.datasource.password=",
			"mosip.hotlist.topic-to-publish=MOSIP_HOTLIST", "mosip.hotlist.crypto.app-id=ADMIN_SERVICES",
			"mosip.hotlist.crypto.ref-id=hotlist_service", "mosip.hotlist.allowedIdTypes=UIN,VID",
			"mosip.hotlist.cleanup-schedule.init-delay=24", "mosip.hotlist.cleanup-schedule.fixed-rate=24",
			"mosip.role.admin.hotlist.postHotlistBlock=HOTLIST_ADMIN",
			"mosip.role.admin.hotlist.getHotlistStatus=HOTLIST_ADMIN",
			"mosip.role.admin.hotlist.postHotlistUnblock=HOTLIST_ADMIN" })
	@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
	@AutoConfigureMockMvc
	class PmsOn {

		@MockitoBean
		io.mosip.admin.packetstatusupdater.util.AuditUtil adminAuditUtil;

		@MockitoBean
		io.mosip.masterdata.utils.AuditUtil masterdataAuditUtil;

		@MockitoBean
		PublisherClient<String, EventModel, HttpHeaders> publisher;

		@MockitoBean(name = "webClient")
		WebClient webClient;

		@MockitoBean
		AuditHelper auditHelper;

		@MockitoBean
		HotlistEventHandler eventHandler;

		@Autowired
		private MockMvc mockMvc;

		@Autowired
		private ConfigurableApplicationContext context;

		@Test
		void wrongMethodAndUnsupportedContentTypeGetHotlistsInvalidRequest() throws Exception {
			hotlistRequestsWithoutAHandler(mockMvc);
		}

		/** The requests of {@code PmsMethodNotAllowedTest}, without the security filters as there. */
		@Test
		void pmsAdminAndMasterdataKeepTheirAnswers() throws Exception {
			MockMvc plain = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
			plain.perform(delete("/v1/policymanager/policies/group/all")).andExpect(status().isMethodNotAllowed())
					.andExpect(jsonPath("$.status").value(405));
			plain.perform(post("/v1/partnermanager/oauth/client").contentType(MediaType.TEXT_PLAIN).content("not json"))
					.andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.status").value(415));
			plain.perform(delete("/v1/admin/lostRid/details/10001100010000120250101000000"))
					.andExpect(status().isMethodNotAllowed()).andExpect(content().string(""));
			plain.perform(post("/v1/admin/bulkupload").contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isUnsupportedMediaType()).andExpect(content().string(""));
			plain.perform(post("/v1/masterdata/title").contentType(MediaType.TEXT_PLAIN).content("not json"))
					.andExpect(status().isInternalServerError())
					.andExpect(jsonPath("$.errors[0].errorCode").value("KER-MSD-500"));
		}
	}
}
