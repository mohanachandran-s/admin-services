package io.mosip.pms.partner.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.pms.common.util.RestUtil;
import io.mosip.pms.partner.dto.KeycloakUserDto;

/**
 * The Keycloak users-extn URL of {@code PartnerHelper#getUserDetailsByPartnerId} (code review finding 4): built from
 * PMS's values ({@code pms.<key>} before {@code <key>}), never from admin's value of the same key.
 */
public class PartnerHelperUserDetailsUrlTest {

	@Test
	public void usersExtnUrlIsBuiltFromThePmsValues() throws Exception {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addFirst(new MapPropertySource("admin-default", Map.of(
				"mosip.iam.admin-url", "http://admin-iam.test/admin/realms/mosip",
				"pms.mosip.iam.admin-url", "http://pms-iam.test/admin/realms/mosip",
				"mosip.iam.users-extn-url", "/users-extn")));
		RestUtil restUtil = mock(RestUtil.class);
		when(restUtil.getApiWithContentType(any(), anyMap(), eq(List.class), eq(MediaType.APPLICATION_JSON)))
				.thenReturn(List.of(Map.of("username", "partner-1")));
		PartnerHelper helper = new PartnerHelper();
		ReflectionTestUtils.setField(helper, "environment", host);
		ReflectionTestUtils.setField(helper, "restUtil", restUtil);
		ReflectionTestUtils.setField(helper, "mapper", new ObjectMapper());

		Optional<KeycloakUserDto> user = helper.getUserDetailsByPartnerId("partner-1");

		assertTrue(user.isPresent());
		assertEquals("partner-1", user.get().getUsername());
		verify(restUtil).getApiWithContentType(
				eq("http://pms-iam.test/admin/realms/mosip/users-extn?username={username}"),
				eq(Map.of("username", "partner-1")), eq(List.class), eq(MediaType.APPLICATION_JSON));
	}
}
