package io.mosip.mergedtest.support;

import java.util.List;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Lazy;

import io.mosip.commons.packet.config.OfflineConfig;
import io.mosip.commons.packet.config.PacketManagerConfig;
import io.mosip.commons.packet.spi.IPacketReader;
import io.mosip.commons.packet.spi.IPacketWriter;

/**
 * Replaces commons-packet-manager's {@link PacketManagerConfig} in the test applications that scan
 * {@code io.mosip.commons}. That class also scans {@code io.mosip.kernel.auth}, so with kernel-auth-adapter on the
 * test classpath it would register the adapter's {@code restTemplate} beans and security filter chain next to the
 * test ones. This class registers the same beans without the adapter's: a test application excludes
 * {@link PacketManagerConfig} from its own scan and imports this class.
 * <p>
 * {@link PacketManagerConfig} itself is a plain bean here: its injection and start-up checks run, its scan does not.
 * {@link OfflineConfig} is left to the application's own scan of {@code io.mosip.commons}.
 */
@Configuration
@EnableCaching
@ComponentScan(basePackages = { "io.mosip.commons.packet.*", "io.mosip.commons.khazana.*",
		"io.mosip.kernel.cbeffutil.*", "io.mosip.kernel.idobjectvalidator.*" }, excludeFilters = {
				@ComponentScan.Filter(type = FilterType.REGEX, pattern = "io.mosip.kernel.cbeffutil.impl.CbeffImpl"),
				@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = { OfflineConfig.class,
						PacketManagerConfig.class }) })
public class PacketManagerTestConfig {

	@Bean
	public PacketManagerConfig packetManagerConfig() {
		return new PacketManagerConfig();
	}

	@Bean
	@Lazy
	public List<IPacketReader> referenceReaderProviders(PacketManagerConfig packetManagerConfig)
			throws ClassNotFoundException {
		return packetManagerConfig.referenceReaderProviders();
	}

	@Bean
	@Lazy
	public List<IPacketWriter> referenceWriterProviders(PacketManagerConfig packetManagerConfig)
			throws ClassNotFoundException {
		return packetManagerConfig.referenceWriterProviders();
	}
}
