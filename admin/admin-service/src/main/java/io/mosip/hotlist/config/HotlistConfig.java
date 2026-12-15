package io.mosip.hotlist.config;

import io.mosip.hotlist.logger.HotlistLogger;
import io.mosip.hotlist.security.HotlistSecurityManager;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.websub.model.EventModel;
import io.mosip.kernel.core.websub.spi.PublisherClient;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;


/**
 * The Class HotlistConfig: the hotlist WebSub topic, scheduling and async support. The entity manager factory
 * it carried in standalone hotlist-service is {@link HotlistDataSourceConfig}'s {@code hotlistEntityManagerFactory}
 * now, without the Hibernate interceptor setting (KL-HOTLIST-001).
 *
 * @author Manoj SP
 */
@Configuration
@EnableTransactionManagement
@EnableScheduling
@EnableAsync
public class HotlistConfig {

	private static Logger mosipLogger = HotlistLogger.getLogger(HotlistConfig.class);

	/** The topic. */
	@Value("${mosip.hotlist.topic-to-publish}")
	private String topic;

	/** The web sub hub url. */
	@Value("${websub.publish.url}")
	private String webSubHubUrl;

	/** The publisher. */
	@Autowired
	private PublisherClient<String, EventModel, HttpHeaders> publisher;

	/**
	 * Register topic.
	 */
	@PostConstruct
	public void registerTopic() {
		try {
			publisher.registerTopic(topic, webSubHubUrl);
		} catch (Exception e) {
			mosipLogger.warn(HotlistSecurityManager.getUser(), "HotlistConfig", "registerTopic",
					"IGNORING THIS ERROR AS TOPIC IS ALREADY REGISTERED - " + e.getMessage());
		}
	}
}
