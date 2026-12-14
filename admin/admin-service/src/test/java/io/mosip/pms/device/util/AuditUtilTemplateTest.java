package io.mosip.pms.device.util;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.mergedadmin.common.audit.AuditRequestDto;

/**
 * Which template sends PMS's audit (code review finding 4, {@code AuditUtil#callAuditManager}): PMS's own self-token
 * template when PMS is embedded in admin-service, so the audit call carries PMS's client token as standalone PMS's
 * did; {@code selfTokenRestTemplate} when that template is absent (PMS on its own).
 */
public class AuditUtilTemplateTest {

	private static final String AUDIT_URL = "http://audit.test/v1/auditmanager/audits";

	private static final String OK_BODY = "{\"id\":null,\"version\":null,\"responsetime\":null,\"metadata\":null,"
			+ "\"response\":{\"status\":true},\"errors\":null}";

	private final AuditUtil auditUtil = new AuditUtil();

	private final RestTemplate selfTokenRestTemplate = mock(RestTemplate.class);

	private final RestTemplate pmsSelfTokenRestTemplate = mock(RestTemplate.class);

	@Before
	public void setUp() {
		ReflectionTestUtils.setField(auditUtil, "auditUrl", AUDIT_URL);
		ReflectionTestUtils.setField(auditUtil, "objectMapper", new ObjectMapper());
		ReflectionTestUtils.setField(auditUtil, "restTemplate", selfTokenRestTemplate);
	}

	@Test
	public void embeddedPmsSendsTheAuditWithItsOwnSelfTokenTemplate() {
		ReflectionTestUtils.setField(auditUtil, "pmsSelfTokenRestTemplate", pmsSelfTokenRestTemplate);
		answerOk(pmsSelfTokenRestTemplate);

		auditUtil.callAuditManager(new AuditRequestDto());

		verify(pmsSelfTokenRestTemplate).exchange(eq(AUDIT_URL), eq(HttpMethod.POST), any(HttpEntity.class),
				eq(String.class));
		verifyNoInteractions(selfTokenRestTemplate);
	}

	@Test
	public void withoutThePmsTemplateTheSelfTokenTemplateSendsTheAudit() {
		answerOk(selfTokenRestTemplate);

		auditUtil.callAuditManager(new AuditRequestDto());

		verify(selfTokenRestTemplate).exchange(eq(AUDIT_URL), eq(HttpMethod.POST), any(HttpEntity.class),
				eq(String.class));
		verifyNoInteractions(pmsSelfTokenRestTemplate);
	}

	private static void answerOk(RestTemplate template) {
		when(template.exchange(eq(AUDIT_URL), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
				.thenReturn(ResponseEntity.ok(OK_BODY));
	}
}
