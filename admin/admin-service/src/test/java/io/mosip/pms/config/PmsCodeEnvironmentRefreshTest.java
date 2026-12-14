package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.StreamSupport;

import org.junit.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

/**
 * Code review finding 3: {@code /actuator/refresh} replaces or adds sources of the application environment. The PMS
 * view must answer from the sources as they are now, as admin does and as standalone PMS did after its own refresh.
 */
public class PmsCodeEnvironmentRefreshTest {

	@Test
	public void aReplacedSourceIsSeenByThePmsView() {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addFirst(new MapPropertySource("configserver:admin",
				Map.of("pms.mosip.iam.module.clientID", "mosip-pms-client", "mosip.kernel.sign-url", "http://old")));
		PmsCodeEnvironment pms = PmsCodeEnvironment.of(host);
		assertNotNull(pms);
		assertEquals("mosip-pms-client", pms.getProperty("mosip.iam.module.clientID"));
		assertEquals("http://old", pms.getProperty("mosip.kernel.sign-url"));

		// what Spring Cloud's refresh does: the source of the same name is replaced by a new object
		host.getPropertySources().replace("configserver:admin", new MapPropertySource("configserver:admin",
				Map.of("pms.mosip.iam.module.clientID", "mosip-pms-client-2", "mosip.kernel.sign-url", "http://new")));

		assertEquals("mosip-pms-client-2", pms.getProperty("mosip.iam.module.clientID"));
		assertEquals("http://new", pms.getProperty("mosip.kernel.sign-url"));
		assertEquals("mosip-pms-client-2", pms.getProperty("mosip.iam.module.clientid"));
		assertEquals("mosip-pms-client-2", Binder.get(pms).bind("mosip.iam.module.client-id", String.class).get());
	}

	@Test
	public void anAddedOrRemovedSourceIsSeenByThePmsView() {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addFirst(new MapPropertySource("configserver:admin",
				Map.of("pms.hibernate.show_sql", "false")));
		PmsCodeEnvironment pms = PmsCodeEnvironment.of(host);
		MutablePropertySources sources = pms.getPropertySources();
		assertNull(pms.getProperty("mosip.pms.new-setting"));
		assertFalse(sources.contains("configserver:refreshed"));
		int sizeBefore = sources.size();

		MapPropertySource refreshed = new MapPropertySource("configserver:refreshed",
				Map.of("pms.mosip.pms.new-setting", "pms-value", "mosip.pms.other", "plain"));
		host.getPropertySources().addFirst(refreshed);
		assertEquals("pms-value", pms.getProperty("mosip.pms.new-setting"));
		assertEquals("plain", pms.getProperty("mosip.pms.other"));
		EnumerablePropertySource<?> prefixed = (EnumerablePropertySource<?>) sources
				.get(PmsCodeEnvironment.PREFIX_SOURCE);
		assertTrue(Arrays.asList(prefixed.getPropertyNames()).contains("mosip.pms.new-setting"));
		// Spring and Spring Cloud also walk the sources with these methods: each must see the host as it is now
		assertTrue(sources.contains("configserver:refreshed"));
		assertEquals(sizeBefore + 1, sources.size());
		assertTrue(sources.stream().anyMatch(source -> source == refreshed));
		assertTrue(StreamSupport.stream(sources.spliterator(), false).anyMatch(source -> source == refreshed));
		assertTrue(sources.toString().contains("configserver:refreshed"));

		host.getPropertySources().remove("configserver:refreshed");
		assertNull(pms.getProperty("mosip.pms.new-setting"));
		assertNull(pms.getProperty("mosip.pms.other"));
		assertFalse(sources.contains("configserver:refreshed"));
		assertEquals(sizeBefore, sources.size());
		assertFalse(sources.stream().anyMatch(source -> source == refreshed));
		assertFalse(sources.toString().contains("configserver:refreshed"));
	}

	@Test
	public void adminStillSeesOnlyThePlainValue() {
		StandardEnvironment host = new StandardEnvironment();
		host.getPropertySources().addFirst(new MapPropertySource("configserver:admin",
				Map.of("pms.mosip.iam.module.clientID", "mosip-pms-client", "mosip.iam.module.clientID",
						"mosip-admin-client")));
		PmsCodeEnvironment pms = PmsCodeEnvironment.of(host);

		assertEquals("mosip-pms-client", pms.getProperty("mosip.iam.module.clientID"));
		assertEquals("mosip-admin-client", host.getProperty("mosip.iam.module.clientID"));
		assertNull("the view adds no source to the application environment",
				host.getPropertySources().get(PmsCodeEnvironment.PREFIX_SOURCE));
	}
}
