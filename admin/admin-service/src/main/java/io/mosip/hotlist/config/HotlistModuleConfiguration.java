package io.mosip.hotlist.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * The hotlist component scan, processed only when {@link HotlistModuleImportConfig} imports it.
 * <p>
 * Deliberately not annotated with {@code @Configuration}, as {@code PmsModuleConfiguration}: no other scan picks it
 * up. {@link HotlistModuleScanFilter} keeps out the wiring that {@link HotlistModuleImportConfig} imports itself.
 * The kernel packages standalone hotlist also scanned (the auth adapter, {@code io.mosip.kernel.websub.api.config})
 * are already in admin-service's own scan.
 */
@ComponentScan(basePackages = HotlistModuleConfiguration.BASE_PACKAGE, excludeFilters = {
		@ComponentScan.Filter(type = FilterType.CUSTOM, classes = HotlistModuleScanFilter.class) })
public class HotlistModuleConfiguration {

	/** The hotlist package root. */
	public static final String BASE_PACKAGE = "io.mosip.hotlist";
}
