package io.mosip.mergedadmin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.mergedtest.pms.AdminApiDocsParityTest;

/**
 * PMS-INTO-ADMIN batch 16 (DESIGN ADR-PMS-4, swagger): without PMS (the context of
 * {@link FullApplicationContextTest}), admin's ungrouped api-docs equal the base golden under the same rules as
 * with PMS embedded ({@link AdminApiDocsParityTest}), so the deltas that rule leaves out come from the springdoc
 * version alignment, not from PMS.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextTest.FullApplication.class)
@AutoConfigureMockMvc
public class AdminApiDocsWithoutPmsParityTest {

	/** As in {@link FullApplicationContextTest}, so that both share one context. */
	@MockitoBean
	private io.mosip.admin.packetstatusupdater.util.AuditUtil adminAuditUtil;

	@MockitoBean
	private io.mosip.masterdata.utils.AuditUtil masterdataAuditUtil;

	@Autowired
	private MockMvc mockMvc;

	@Test
	public void adminApiDocsWithoutPmsEqualTheBaseApiDocs() throws Exception {
		String body = mockMvc.perform(get("/v1/admin/v3/api-docs")).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		AdminApiDocsParityTest.assertEqualsBaseApiDocs(new ObjectMapper().readTree(body));
	}
}
