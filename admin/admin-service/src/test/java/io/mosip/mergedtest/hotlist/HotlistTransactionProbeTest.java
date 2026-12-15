package io.mosip.mergedtest.hotlist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.mosip.hotlist.config.HotlistDataSourceConfig;
import io.mosip.hotlist.dto.HotlistRequestResponseDTO;
import io.mosip.hotlist.security.HotlistSecurityManager;
import io.mosip.hotlist.service.HotlistService;
import jakarta.persistence.EntityManagerFactory;

/**
 * C1 (ADR-HTL-2): a {@code HotlistServiceImpl} write runs in one transaction of {@code hotlistTransactionManager}.
 * <p>
 * After both rows (hotlist and history) are saved the service calls {@code HotlistEventHandler}; the mocked handler
 * observes the transaction there, and in the second case throws. That throw only stands in for a later step that
 * fails inside the transaction: the real handler publishes through {@code @Async} and cannot fail the write this way.
 * The real asynchronous publish is covered by {@code HotlistEventAndCleanupContextTest}. With the jakarta
 * {@code @Transactional} of standalone hotlist the annotation would bind admin's {@code @Primary masterTxManager}:
 * the hotlist entity manager factory would have no resource bound and each repository save would commit on its
 * own, leaving both rows behind.
 */
public class HotlistTransactionProbeTest extends HotlistContextTestSupport {

	private static final String ID_TYPE = "UIN";

	@Autowired
	private HotlistService hotlistService;

	@Autowired
	@Qualifier(HotlistDataSourceConfig.ENTITY_MANAGER_FACTORY)
	private EntityManagerFactory hotlistEntityManagerFactory;

	@Autowired
	@Qualifier("hotlistDataSource")
	private DataSource hotlistDataSource;

	@After
	public void cleanUp() {
		JdbcTemplate jdbc = new JdbcTemplate(hotlistDataSource);
		jdbc.update("DELETE FROM hotlist.hotlist_h");
		jdbc.update("DELETE FROM hotlist.hotlist");
		Mockito.reset(eventHandler);
	}

	@Test
	public void writeRunsInTheHotlistTransaction() throws Exception {
		AtomicReference<Object> boundResource = new AtomicReference<>();
		AtomicBoolean active = new AtomicBoolean();
		doAnswer(invocation -> {
			boundResource.set(TransactionSynchronizationManager.getResource(hotlistEntityManagerFactory));
			active.set(TransactionSynchronizationManager.isActualTransactionActive());
			return null;
		}).when(eventHandler).publishEvent(anyString(), anyString(), anyString(), any());

		hotlistService.block(request("1111111111"));

		assertNotNull("no entity manager bound to hotlistEntityManagerFactory during the write", boundResource.get());
		assertTrue("no transaction active during the write", active.get());
		assertEquals(1, rows("hotlist.hotlist", "1111111111"));
		assertEquals(1, rows("hotlist.hotlist_h", "1111111111"));
	}

	@Test
	public void aFailingLaterStepLeavesNoRow() {
		doAnswer(invocation -> {
			throw new IllegalStateException("forced failure after both saves");
		}).when(eventHandler).publishEvent(anyString(), anyString(), anyString(), any());

		assertThrows(IllegalStateException.class, () -> hotlistService.block(request("2222222222")));

		assertEquals(0, rows("hotlist.hotlist", "2222222222"));
		assertEquals(0, rows("hotlist.hotlist_h", "2222222222"));
	}

	private static HotlistRequestResponseDTO request(String id) {
		HotlistRequestResponseDTO request = new HotlistRequestResponseDTO();
		request.setId(id);
		request.setIdType(ID_TYPE);
		return request;
	}

	private int rows(String table, String id) {
		Integer count = new JdbcTemplate(hotlistDataSource).queryForObject(
				"SELECT COUNT(*) FROM " + table + " WHERE id_hash = ? AND id_type = ?", Integer.class,
				HotlistSecurityManager.hash(id.getBytes()), ID_TYPE);
		return count == null ? 0 : count;
	}
}
