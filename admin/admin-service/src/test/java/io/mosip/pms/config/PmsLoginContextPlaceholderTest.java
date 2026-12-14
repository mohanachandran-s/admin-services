package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.pms.config.AuthRestTemplateConfig;

/**
 * The PMS login child context resolves placeholders as standalone PMS does: an unresolvable placeholder (the
 * PMS client secret that the stack passes as an environment variable) fails the startup instead of reaching
 * Keycloak as literal text.
 */
public class PmsLoginContextPlaceholderTest {

	private static final String SECRET_KEY = "mosip.pms.client.secret";

	@Test
	public void missingClientSecretFailsLoginContextStartup() {
		try (GenericApplicationContext main = mainContext(false)) {
			BeanCreationException failure = assertThrows(BeanCreationException.class,
					() -> PmsLoginContextConfig.createLoginContext(main));
			assertTrue(failure.getMostSpecificCause().getMessage(),
					failure.getMostSpecificCause().getMessage().contains(SECRET_KEY));
		}
	}

	@Test
	public void missingClientSecretFailsLoginEnvironmentLookup() {
		try (GenericApplicationContext main = mainContext(false)) {
			ConfigurableEnvironment environment = PmsLoginContextConfig.loginEnvironment(main.getEnvironment());
			IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
					() -> environment.getProperty("mosip.iam.module.clientsecret"));
			assertTrue(failure.getMessage(), failure.getMessage().contains(SECRET_KEY));
		}
	}

	@Test
	public void suppliedClientSecretReachesLoginService() {
		try (GenericApplicationContext main = mainContext(true);
				var child = PmsLoginContextConfig.createLoginContext(main)) {
			Object loginService = child.getBean("loginServiceImpl");
			assertEquals("test-only-pms-secret", ReflectionTestUtils.getField(loginService, "clientSecret"));
		}
	}

	private static GenericApplicationContext mainContext(boolean withSecret) {
		Map<String, Object> pmsConfig = new LinkedHashMap<>();
		pmsConfig.put("pms.mosip.iam.module.clientsecret", "${" + SECRET_KEY + "}");
		pmsConfig.put("pms.spring.application.name", "partner-management");
		pmsConfig.put("pms.mosip.iam.module.clientid", "mosip-pms-client");
		pmsConfig.put("pms.mosip.iam.module.admin_realm_id", "mosip");
		pmsConfig.put("pms.mosip.iam.module.redirecturi", "http://localhost/v1/partnermanager/login-redirect/");
		pmsConfig.put("pms.mosip.iam.authorization_endpoint", "http://localhost:8080/auth");
		pmsConfig.put("pms.mosip.iam.token_endpoint", "http://localhost:8080/token");
		pmsConfig.put("pms.auth.allowed.urls", "http://localhost/");
		if (withSecret) {
			// test-only value; the stack supplies it as an environment variable
			pmsConfig.put(SECRET_KEY, "test-only-pms-secret");
		}
		GenericApplicationContext main = new GenericApplicationContext();
		main.getEnvironment().getPropertySources().addLast(new MapPropertySource("pmsTestConfig", pmsConfig));
		main.registerBean(AuthRestTemplateConfig.AUTH_REST_TEMPLATE, RestTemplate.class, () -> new RestTemplate());
		main.registerBean(PmsLoginContextConfig.SELF_TOKEN_REST_TEMPLATE, RestTemplate.class, () -> new RestTemplate());
		main.registerBean(ObjectMapper.class, () -> new ObjectMapper());
		main.registerBean(AntPathMatcher.class, () -> new AntPathMatcher());
		main.refresh();
		return main;
	}
}
