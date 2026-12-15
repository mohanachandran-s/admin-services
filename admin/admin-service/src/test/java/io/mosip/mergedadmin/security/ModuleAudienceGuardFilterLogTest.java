package io.mosip.mergedadmin.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;

/**
 * HOTLIST-INTO-ADMIN SEC-1: a rejected request logs the audience rule that decided it (the module's path prefix, or
 * the default rule), never the request path, which can carry an id. The 401 answer is unchanged.
 */
class ModuleAudienceGuardFilterLogTest {

	private static final String ID = "4785213690";

	private final ModuleAudienceGuardFilter filter = new ModuleAudienceGuardFilter(List.of(
			new ModuleAudiencePathRule(List.of("/v1/hotlist"), AudienceCheck.of(true, List.of("mosip-hotlist-client")))),
			AudienceCheck.of(true, List.of("mosip-admin-client")));

	private final Logger logger = (Logger) LoggerFactory.getLogger(ModuleAudienceGuardFilter.class);

	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

	private Level level;

	@BeforeEach
	void attach() {
		level = logger.getLevel();
		logger.setLevel(Level.ERROR);
		appender.start();
		logger.addAppender(appender);
	}

	@AfterEach
	void detach() {
		logger.detachAppender(appender);
		logger.setLevel(level);
		SecurityContextHolder.clearContext();
	}

	@Test
	void rejectionOnAModulePathLogsTheRulePrefixNotThePath() throws Exception {
		MockHttpServletResponse response = reject("/v1/hotlist/status/UIN/" + ID, "mosip-pms-client");

		assertEquals(401, response.getStatus());
		assertTrue(response.getContentAsString().contains(ModuleAudienceGuardFilter.UNAUTHORIZED_CODE));
		String message = onlyMessage();
		assertTrue(message.endsWith("/v1/hotlist"), message);
		assertFalse(message.contains(ID), message);
		assertFalse(message.contains("/status"), message);
	}

	@Test
	void rejectionOnAnotherPathLogsTheDefaultRule() throws Exception {
		MockHttpServletResponse response = reject("/v1/masterdata/users/" + ID, "mosip-hotlist-client");

		assertEquals(401, response.getStatus());
		String message = onlyMessage();
		assertTrue(message.endsWith(ModuleAudienceGuardFilter.DEFAULT_RULE), message);
		assertFalse(message.contains(ID), message);
	}

	private MockHttpServletResponse reject(String path, String audience) throws Exception {
		authenticateAs(ModuleAudienceGuardFilterTest.token("\"" + audience + "\"", null));
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(new MockHttpServletRequest("GET", path), response, chain);
		assertNull(chain.getRequest(), path);
		return response;
	}

	private String onlyMessage() {
		assertEquals(1, appender.list.size());
		String message = appender.list.get(0).getFormattedMessage();
		assertNotNull(message);
		return message;
	}

	private static void authenticateAs(String token) {
		MosipUserDto user = new MosipUserDto();
		user.setUserId("user");
		user.setRole("HOTLIST_ADMIN");
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
				new AuthUserDetails(user, token), token, AuthorityUtils.createAuthorityList("ROLE_HOTLIST_ADMIN")));
	}
}
