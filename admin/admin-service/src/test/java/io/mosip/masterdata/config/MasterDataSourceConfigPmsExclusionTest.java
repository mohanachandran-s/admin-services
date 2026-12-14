package io.mosip.masterdata.config;

import static org.junit.Assert.assertFalse;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * PMS-INTO-ADMIN batch 12: admin's mosip_master persistence unit never reaches PMS's entities or
 * repositories, which stay on PMS's own datasource ({@code PartnerManagerDataSourceConfig}).
 */
public class MasterDataSourceConfigPmsExclusionTest {

	@Test
	public void masterPersistenceUnitExcludesPms() {
		EnableJpaRepositories repositories = MasterDataSourceConfig.class.getAnnotation(EnableJpaRepositories.class);
		List<String> packages = new ArrayList<>(List.of(MasterDataSourceConfig.MASTER_ENTITY_PACKAGES));
		packages.addAll(List.of(repositories.basePackages()));
		packages.addAll(List.of(repositories.value()));
		for (String pkg : packages) {
			// a package that is io.mosip.pms, inside it, or a parent of it (io.mosip, io.mosip.*)
			assertFalse(pkg, pkg.startsWith("io.mosip.pms") || "io.mosip.pms".startsWith(pkg.replace(".*", ""))
					|| pkg.contains("*"));
		}
	}
}
