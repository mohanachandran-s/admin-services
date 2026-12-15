package io.mosip.hotlist.job;

import io.mosip.hotlist.config.job.HotlistScheduledCleanupJob;
import io.mosip.hotlist.repository.HotlistRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.when;

/**
 * @author Manoj SP
 *
 */
@ExtendWith(MockitoExtension.class)
public class HotlistScheduledCleanupJobTest {

	@InjectMocks
	private HotlistScheduledCleanupJob job;

	@Mock
	private HotlistRepository repo;

	@Test
	public void cleanupUnblockedIdsTest() {
		when(repo.findByStatusAndExpiryTimestampAndIsDeleted(any(), any(), any())).thenReturn(Collections.emptyList());
		job.cleanupUnblockedIds();
	}

	@Test
	public void cleanupUnblockedIdsTestException() {
		when(repo.findByStatusAndExpiryTimestampAndIsDeleted(any(), any(), any())).thenThrow(new NullPointerException());
		job.cleanupUnblockedIds();
	}

	@Test
	public void cleanupExpiredIdsTest() {
		when(repo.findByStatusAndExpiryTimestampAndIsDeleted(any(), any(), any())).thenReturn(Collections.emptyList());
		job.cleanupUnblockedIds();
	}

	@Test
	public void cleanupExpiredIdsTestException() {
		when(repo.findByStatusAndExpiryTimestampAndIsDeleted(any(), any(), any())).thenThrow(new NullPointerException());
		job.cleanupUnblockedIds();
	}

	@Test
	public void cleanupDeletedIdsTest() {
		when(repo.findByStatusAndExpiryTimestampAndIsDeleted(any(), any(), any())).thenReturn(Collections.emptyList());
		job.cleanupUnblockedIds();
	}

	@Test
	public void cleanupDeletedIdsException() {
		when(repo.findByStatusAndExpiryTimestampAndIsDeleted(any(), any(), any())).thenThrow(new NullPointerException());
		job.cleanupUnblockedIds();
	}

}
