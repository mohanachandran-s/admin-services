package io.mosip.hotlist.event;

import io.mosip.hotlist.constant.HotlistErrorConstants;
import io.mosip.hotlist.exception.HotlistRetryException;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.core.websub.spi.PublisherClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;

/**
 * @author Manoj SP
 *
 */
@ExtendWith(MockitoExtension.class)
public class HotlistEventHandlerTest {

	@InjectMocks
	private HotlistEventHandler handler;

	@Mock
	private PublisherClient<String, EventModel, HttpHeaders> publisher;

	@Test
	public void testPublishEvent() {
		handler.publishEvent("id", "idType", "status", DateUtils2.getUTCCurrentDateTime());
	}

	@Test
	public void testPublishEventError() {
		try {
			doThrow(new NullPointerException()).when(publisher).publishUpdate(Mockito.any(), Mockito.any(),
					Mockito.any(), Mockito.any(), Mockito.any());
			handler.publishEvent("id", "idType", "status", DateUtils2.getUTCCurrentDateTime());
		} catch (HotlistRetryException e) {
			assertTrue(e.getErrorCode().contentEquals(HotlistErrorConstants.UNKNOWN_ERROR.getErrorCode()));
			assertTrue(e.getErrorText().contentEquals(HotlistErrorConstants.UNKNOWN_ERROR.getErrorMessage()));
		}
	}
}
