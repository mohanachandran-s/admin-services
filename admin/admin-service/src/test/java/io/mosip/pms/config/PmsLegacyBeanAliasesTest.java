/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.junit4.SpringRunner;

import io.mosip.pms.common.util.MapperUtils;
import io.mosip.pms.common.util.PageUtils;
import io.mosip.pms.common.validator.FilterColumnValidator;
import io.mosip.pms.device.util.AuditUtil;
import io.mosip.pms.partner.controller.RoleController;
import io.mosip.pms.partner.dto.AuthorizedRolesDto;
import io.mosip.pms.test.PartnerManagementServiceTest;

/**
 * PMS-INTO-ADMIN: the PMS beans carry only their pms-prefixed names. PMS no longer runs standalone
 * (DESIGN section 3.1), so the old names are not registered as aliases any more and stay free for the admin
 * beans; the cases of the dropped {@code PmsLegacyBeanAliases} are retired (decision
 * oq8_retire_standalone_tests).
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = PartnerManagementServiceTest.class)
public class PmsLegacyBeanAliasesTest {

	@Autowired
	private ApplicationContext applicationContext;

	@Autowired
	private ConfigurableListableBeanFactory beanFactory;

	@Test
	public void renamedBeansCarryNoOldName() {
		assertTrue(applicationContext.getBean("pmsAuthorizedRoles") instanceof AuthorizedRolesDto);
		assertTrue(applicationContext.getBean("pmsDeviceAuditUtil") instanceof AuditUtil);
		assertTrue(applicationContext.containsBean("pmsPolicyRegisterReqResFilter"));
		for (String oldName : new String[] { "authorizedRoles", "auditUtil", "registerReqResFilter" }) {
			assertFalse(oldName, applicationContext.containsBean(oldName));
		}
		for (String newName : new String[] { "pmsAuthorizedRoles", "pmsDeviceAuditUtil",
				"pmsPolicyRegisterReqResFilter" }) {
			assertEquals(newName, 0, beanFactory.getAliases(newName).length);
		}
	}

	@Test
	public void contextUsesPmsPrefixedNames() {
		assertTrue(applicationContext.getBean("pmsMapperUtils") instanceof MapperUtils);
		assertTrue(applicationContext.getBean("pmsPageUtils") instanceof PageUtils);
		assertTrue(applicationContext.getBean("pmsFilterColumnValidator") instanceof FilterColumnValidator);
		assertTrue(applicationContext.getBean("pmsRoleController") instanceof RoleController);
		assertTrue(applicationContext.containsBean("pmsRoleServiceImpl"));
		assertTrue(applicationContext.containsBean("pmsPolicyApiExceptionHandler"));
		assertTrue(applicationContext.containsBean("pmsSwaggerConfig"));
		assertTrue(applicationContext.containsBean("pmsOpenApiProperties"));
		assertFalse(applicationContext.containsBean("pmsOpenApi"));
		assertFalse(applicationContext.containsBean("roleController"));
		assertFalse(applicationContext.containsBean("openApi"));
	}
}
