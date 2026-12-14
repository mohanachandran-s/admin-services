/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;

import io.mosip.kernel.auditmanager.dto.AuthorizedRolesDto;
import io.mosip.pms.common.helper.FilterHelper;
import io.mosip.pms.common.helper.SearchHelper;
import io.mosip.pms.common.helper.WebSubPublisher;
import io.mosip.pms.common.util.PageUtils;
import io.mosip.pms.common.util.RestUtil;
import io.mosip.pms.common.validator.FilterColumnValidator;

/**
 * The PMS module wiring shared by the standalone PMS application
 * ({@code io.mosip.pms.service.PartnerManagementService}) and by a host
 * application that embeds PMS (admin-service): the component scan and the
 * pms-common imports.
 * <p>
 * Deliberately not annotated with {@code @Configuration}: it is processed only
 * when a host imports it, never picked up by a component scan of
 * {@code io.mosip.pms.*} (for example the test application's own scan), so a
 * context that does not import it keeps its own scan and filters.
 */
@Import(value = { WebSubPublisher.class, RestUtil.class, FilterColumnValidator.class, FilterHelper.class,
		SearchHelper.class, PageUtils.class })
@ComponentScan(basePackages = { "io.mosip.pms.*", "io.mosip.kernel.websub.api.config",
		"io.mosip.kernel.templatemanager.velocity.builder", "${mosip.auth.adapter.impl.basepackage}",
		"io.mosip.kernel.authcodeflowproxy.*" }, excludeFilters = {
				@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, value = AuthorizedRolesDto.class),
				@ComponentScan.Filter(type = FilterType.CUSTOM, classes = PmsModuleScanFilter.class) })
public class PmsModuleConfiguration {

}
