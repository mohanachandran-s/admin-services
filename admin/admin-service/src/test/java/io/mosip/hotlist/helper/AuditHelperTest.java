package io.mosip.hotlist.helper;

import io.mosip.hotlist.builder.AuditRequestBuilder;
import io.mosip.hotlist.builder.RestRequestBuilder;
import io.mosip.hotlist.constant.AuditEvents;
import io.mosip.hotlist.constant.AuditModules;
import io.mosip.hotlist.constant.HotlistErrorConstants;
import io.mosip.hotlist.exception.HotlistAppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;

/**
 * @author Manoj SP
 *
 */
@ExtendWith(MockitoExtension.class)
public class AuditHelperTest {

	@Mock
	RestHelper restHelper;

	@InjectMocks
	AuditHelper auditHelper;

	@Autowired
	MockMvc mockMvc;

	@Mock
	AuditRequestBuilder auditBuilder;

	@Mock
	RestRequestBuilder restBuilder;

	@Autowired
	Environment env;

	@BeforeEach
	public void before() {
		ReflectionTestUtils.setField(auditBuilder, "env", env);
		ReflectionTestUtils.setField(restBuilder, "env", env);
	}

	@Test
	public void testAudit() {
		auditHelper.audit(AuditModules.HOTLIST_SERVICE, AuditEvents.BLOCK_REQUEST, "id", "rid", "desc");
	}

	@Test
	public void testAuditFailure() throws HotlistAppException {
		when(restBuilder.buildRequest(Mockito.any(), Mockito.any(), Mockito.any()))
				.thenThrow(new HotlistAppException(HotlistErrorConstants.AUTHORIZATION_FAILED));
		auditHelper.audit(AuditModules.HOTLIST_SERVICE, AuditEvents.BLOCK_REQUEST, "id", "RID", "desc");
	}

	@Test
	public void testAuditError() {
		auditHelper.auditError(AuditModules.HOTLIST_SERVICE, AuditEvents.BLOCK_REQUEST, "id", "RID",
				new HotlistAppException(HotlistErrorConstants.AUTHORIZATION_FAILED));
	}

}
