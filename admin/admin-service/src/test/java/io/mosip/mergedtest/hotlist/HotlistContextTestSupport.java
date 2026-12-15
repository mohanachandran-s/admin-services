package io.mosip.mergedtest.hotlist;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import javax.validation.Validator;

import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import io.mosip.commons.packet.config.PacketManagerConfig;
import io.mosip.commons.packet.impl.OnlinePacketCryptoServiceImpl;
import io.mosip.commons.packet.keeper.PacketKeeper;
import io.mosip.hotlist.config.HotlistModuleImportConfig;
import io.mosip.hotlist.event.HotlistEventHandler;
import io.mosip.hotlist.helper.AuditHelper;
import io.mosip.kernel.authcodeflowproxy.api.config.AuthCodeProxyConfig;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.core.websub.spi.PublisherClient;
import io.mosip.kernel.datamapper.orika.impl.DataMapperImpl;
import io.mosip.mergedtest.support.PacketManagerTestConfig;
import io.mosip.pms.config.PmsModuleImportConfig;

/**
 * The whole admin-service application with hotlist switched on ({@code mosip.admin.module.hotlist.enabled=true}),
 * shared by the hotlist context tests so that they run in one cached context. PMS stays off (test configuration).
 * <p>
 * Hotlist gets its own H2 database {@code jdbc:h2:mem:hotlist}, separate from the master one, built from
 * {@code hotlist-schema.sql} (the {@code mosip_hotlist} DDL). No dialect is configured, so Hibernate detects it
 * (C4). Outgoing calls are mocked: the WebSub publisher and the hotlist event handler (no event leaves the test),
 * the hotlist audit helper and the {@code WebClient} it would use, and admin's and masterdata's audit utilities.
 */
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
@RunWith(SpringRunner.class)
@AutoConfigureMockMvc
public abstract class HotlistContextTestSupport {

	/**
	 * The application as {@code AdminBootApplication} assembles it, with the test-only differences of
	 * {@code FullApplicationContextTest.FullApplication} (same scan, same excludes, same stubs).
	 */
	@SpringBootApplication(exclude = { DataSourceAutoConfiguration.class,
			DataSourceTransactionManagerAutoConfiguration.class, HibernateJpaAutoConfiguration.class })
	@ComponentScan(value = { "io.mosip.admin.*", "io.mosip.mergedadmin.*", "io.mosip.commons.*",
			"io.mosip.kernel.idvalidator.rid.*", "io.mosip.kernel.biometrics.*", "io.mosip.kernel.authcodeflowproxy.*",
			"io.mosip.masterdata.*", "io.mosip.kernel.core.datamapper.*", "io.mosip.kernel.core.websub.*",
			"io.mosip.kernel.idgenerator.regcenterid.*", "io.mosip.kernel.idgenerator.machineid.*",
			"io.mosip.kernel.websub.api.*", "io.mosip.kernel.applicanttype.*", "io.mosip.kernel.core.idgenerator.*",
			"io.mosip.kernel.core.logger.config" }, excludeFilters = {
					@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = { DataMapperImpl.class }),
					@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = { PacketManagerConfig.class }),
					@ComponentScan.Filter(type = FilterType.ASPECTJ, pattern = "io.mosip.kernel.lkeymanager.repository.*"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ, pattern = "io.mosip.masterdata.TestBootApplication"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ, pattern = "io.mosip.masterdata.config.TestConfig"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ,
							pattern = "io.mosip.masterdata.config.TestSecurityConfig"),
					@ComponentScan.Filter(type = FilterType.ASPECTJ,
							pattern = "io.mosip.admin.packetstatusupdater.config.TestConfig"),
					@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = { AuthCodeProxyConfig.class }) })
	@Import({ PmsModuleImportConfig.class, HotlistModuleImportConfig.class, PacketManagerTestConfig.class })
	public static class FullApplication {

		@Bean
		public RestTemplate restTemplate() {
			RestTemplate restTemplate = new RestTemplate();
			MockRestServiceServer.createServer(restTemplate).expect(requestTo(endsWith("/applicanttype.mvel")))
					.andExpect(method(HttpMethod.GET))
					.andRespond(withSuccess().body("def getApplicantType() { return '000'; }"));
			return restTemplate;
		}

		@Bean
		public RestTemplate selfTokenRestTemplate() {
			return new RestTemplate();
		}

		@Bean
		@Primary
		public OnlinePacketCryptoServiceImpl onlineCrypto() {
			return Mockito.mock(OnlinePacketCryptoServiceImpl.class);
		}

		@Bean
		@Primary
		public PacketKeeper packetKeeper() {
			return Mockito.mock(PacketKeeper.class);
		}

		@Bean
		public Validator validator() {
			return Mockito.mock(Validator.class);
		}
	}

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
}
