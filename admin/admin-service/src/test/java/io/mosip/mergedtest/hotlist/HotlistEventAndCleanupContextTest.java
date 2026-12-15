package io.mosip.mergedtest.hotlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.reactive.function.client.WebClient;

import io.mosip.hotlist.config.HotlistModuleImportConfig;
import io.mosip.hotlist.dto.HotlistRequestResponseDTO;
import io.mosip.hotlist.event.HotlistEventHandler;
import io.mosip.hotlist.helper.AuditHelper;
import io.mosip.hotlist.security.HotlistSecurityManager;
import io.mosip.hotlist.service.HotlistService;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.core.websub.spi.PublisherClient;

/**
 * HOTLIST-INTO-ADMIN FCR-2 (AC-3): in the merged process the real {@link HotlistEventHandler} publishes a block and
 * an unblock to the WebSub topic {@code mosip.hotlist.topic-to-publish}, on an async thread through admin's executor
 * and the retry aspect, and the three hotlist cleanup jobs are registered with the configured schedule.
 * <p>
 * The application and the mocks of {@link HotlistContextTestSupport}, except that the hotlist event handler is the
 * real one: only the outbound WebSub {@link PublisherClient} is mocked. The cleanup schedule here (init delay 48 h,
 * rate 12 h) differs from the shared one so that the test proves the configured values reach the jobs.
 * </p>
 */
@SpringBootTest(classes = HotlistContextTestSupport.FullApplication.class, properties = {
		HotlistModuleImportConfig.ENABLED_PROPERTY + "=true",
		"mosip.hotlist.datasource.driverClassName=org.h2.Driver",
		"mosip.hotlist.datasource.url=jdbc:h2:mem:hotlist;DB_CLOSE_DELAY=-1;INIT=RUNSCRIPT FROM 'classpath:hotlist-schema.sql'",
		"mosip.hotlist.datasource.username=sa", "mosip.hotlist.datasource.password=",
		"mosip.hotlist.topic-to-publish=MOSIP_HOTLIST", "mosip.hotlist.crypto.app-id=ADMIN_SERVICES",
		"mosip.hotlist.crypto.ref-id=hotlist_service", "mosip.hotlist.allowedIdTypes=UIN,VID",
		"mosip.hotlist.cleanup-schedule.init-delay=48", "mosip.hotlist.cleanup-schedule.fixed-rate=12",
		"mosip.role.admin.hotlist.postHotlistBlock=HOTLIST_ADMIN",
		"mosip.role.admin.hotlist.getHotlistStatus=HOTLIST_ADMIN",
		"mosip.role.admin.hotlist.postHotlistUnblock=HOTLIST_ADMIN" })
class HotlistEventAndCleanupContextTest {

	private static final String TOPIC = "MOSIP_HOTLIST";

	private static final String HUB_URL = "http://localhost:8080/websub";

	private static final String ID_TYPE = "UIN";

	private static final long HOUR_MS = 60L * 60 * 1000;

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

	@Autowired
	private HotlistService hotlistService;

	@Autowired
	private HotlistEventHandler eventHandler;

	@Autowired
	private List<ScheduledTaskHolder> scheduledTaskHolders;

	@Autowired
	@Qualifier("hotlistDataSource")
	private DataSource hotlistDataSource;

	@AfterEach
	void cleanUp() {
		JdbcTemplate jdbc = new JdbcTemplate(hotlistDataSource);
		jdbc.update("DELETE FROM hotlist.hotlist_h");
		jdbc.update("DELETE FROM hotlist.hotlist");
		Mockito.reset(publisher);
	}

	@Test
	void theRealHandlerIsWired() {
		assertFalse(Mockito.mockingDetails(eventHandler).isMock(), "the hotlist event handler must be the real bean");
		assertTrue(AopUtils.isAopProxy(eventHandler), "@Async/@WithRetry must proxy the handler");
	}

	@Test
	void blockAndUnblockPublishToTheHotlistTopicAsynchronously() throws Exception {
		Map<String, String> publishingThreads = new ConcurrentHashMap<>();
		doAnswer(invocation -> {
			EventModel model = invocation.getArgument(1);
			publishingThreads.put(String.valueOf(model.getEvent().getData().get("status")),
					Thread.currentThread().getName());
			return null;
		}).when(publisher).publishUpdate(any(), any(EventModel.class), any(), any(), any());
		String id = "5555555555";
		String idHash = HotlistSecurityManager.hash(id.getBytes());

		hotlistService.block(request(id));
		EventModel blocked = published(1);
		assertEvent(blocked, idHash, "BLOCKED");

		hotlistService.unblock(request(id));
		EventModel unblocked = published(2);
		assertEvent(unblocked, idHash, "UNBLOCKED");

		String testThread = Thread.currentThread().getName();
		assertEquals(Set.of("BLOCKED", "UNBLOCKED"), publishingThreads.keySet());
		publishingThreads.values().forEach(thread -> assertNotEquals(testThread, thread, "published on the caller"));
	}

	@Test
	void cleanupJobsAreScheduledWithTheConfiguredSchedule() {
		Map<String, FixedRateTask> jobs = scheduledTaskHolders.stream()
				.flatMap(holder -> holder.getScheduledTasks().stream()).map(ScheduledTask::getTask)
				.filter(task -> task.toString().contains("HotlistScheduledCleanupJob"))
				.filter(FixedRateTask.class::isInstance).map(FixedRateTask.class::cast)
				.collect(Collectors.toMap(task -> methodName(task.toString()), task -> task, (a, b) -> a));

		assertEquals(Set.of("cleanupUnblockedIds", "cleanupExpiredIds", "cleanupDeletedIds"), jobs.keySet());
		jobs.values().forEach(job -> {
			assertEquals(Duration.ofMillis(12 * HOUR_MS), job.getIntervalDuration(), job::toString);
			assertEquals(Duration.ofMillis(48 * HOUR_MS), job.getInitialDelayDuration(), job::toString);
		});
	}

	/** The event of the {@code count}-th publish, awaited on the async thread. */
	private EventModel published(int count) {
		ArgumentCaptor<EventModel> payload = ArgumentCaptor.forClass(EventModel.class);
		verify(publisher, timeout(10_000).times(count)).publishUpdate(eq(TOPIC), payload.capture(),
				eq(MediaType.APPLICATION_JSON_VALUE), isNull(), eq(HUB_URL));
		return payload.getAllValues().get(count - 1);
	}

	private static void assertEvent(EventModel model, String idHash, String status) {
		assertEquals(TOPIC, model.getTopic());
		assertNotNull(model.getPublisher());
		assertNotNull(model.getPublishedOn());
		assertNotNull(model.getEvent().getId());
		Map<String, Object> data = model.getEvent().getData();
		assertEquals(idHash, data.get("id"));
		assertEquals(ID_TYPE, data.get("idType"));
		assertEquals(status, data.get("status"));
		assertTrue(data.containsKey("expiryTimestamp"));
	}

	private static String methodName(String task) {
		String name = task.substring(task.lastIndexOf('.') + 1);
		int end = name.indexOf('(');
		return end < 0 ? name : name.substring(0, end);
	}

	private static HotlistRequestResponseDTO request(String id) {
		HotlistRequestResponseDTO request = new HotlistRequestResponseDTO();
		request.setId(id);
		request.setIdType(ID_TYPE);
		return request;
	}
}
