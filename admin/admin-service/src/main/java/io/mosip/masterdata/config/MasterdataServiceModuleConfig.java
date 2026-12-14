package io.mosip.masterdata.config;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.mosip.masterdata.exception.MasterDataApiExceptionHandler;
import io.mosip.mergedadmin.module.ServiceModule;
import io.mosip.mergedadmin.web.ApiPathPrefixConfig;
import io.mosip.mergedadmin.web.ModuleActuatorAliasFilter;

/**
 * masterdata's declaration for the merged application's web layer.
 * <p>
 * Every masterdata endpoint is also served under {@code /v1/admin/masterdata} (admin's
 * {@code AdminMasterdataPathConfig}), so unmapped paths there are answered by masterdata's
 * catch-all too, as masterdata answered them behind admin's proxy before the merge.
 * </p>
 */
@Configuration
public class MasterdataServiceModuleConfig {

	@Bean
	public ServiceModule masterdataServiceModule(ObjectProvider<MasterDataApiExceptionHandler> exceptionHandler) {
		return new ServiceModule("masterdata", ApiPathPrefixConfig.MASTERDATA_PREFIX, List.of("io.mosip.masterdata"),
				List.of(ApiPathPrefixConfig.MASTERDATA_PREFIX, ApiPathPrefixConfig.ADMIN_PREFIX + "/masterdata"),
				(request, e) -> {
					MasterDataApiExceptionHandler handler = exceptionHandler.getIfAvailable();
					return handler == null ? null : handler.defaultErrorHandler(request, e);
				});
	}

	/**
	 * Keeps {@code /v1/masterdata/actuator/{health[/**],info,prometheus}} of standalone masterdata (its context
	 * path was {@code /v1/masterdata}) working on admin's actuator, as {@code pmsActuatorAliasFilter} does for
	 * {@code /v1/partnermanager} (DESIGN ADR-PMS-4). Without it the path is unmapped and masterdata's catch-all
	 * answers HTTP 500 {@code KER-MSD-500} (b20_fix_round C; the api-test rigs probe this URL). Registered before
	 * the Spring Security chain, so the forwarded request is authorised on admin's actuator path.
	 *
	 * @param securityFilterOrder the order of the Spring Security filter chain
	 * @param actuatorBasePath    admin's actuator base path
	 * @return the filter registration
	 */
	@Bean
	public FilterRegistrationBean<ModuleActuatorAliasFilter> masterdataActuatorAliasFilter(
			@Value("${spring.security.filter.order:-100}") int securityFilterOrder,
			@Value("${management.endpoints.web.base-path:/actuator}") String actuatorBasePath) {
		FilterRegistrationBean<ModuleActuatorAliasFilter> registration = new FilterRegistrationBean<>(
				ModuleActuatorAliasFilter.actuatorOnly(ApiPathPrefixConfig.MASTERDATA_PREFIX, actuatorBasePath));
		registration.setOrder(securityFilterOrder - 1);
		return registration;
	}
}
