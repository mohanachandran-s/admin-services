/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.service;

import io.mosip.kernel.auditmanager.dto.AuthorizedRolesDto;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

import io.mosip.pms.config.PmsModuleConfiguration;
import io.mosip.pms.config.PmsModuleScanFilter;

@SpringBootApplication
// pms-common imports and component scan: shared with the host application (admin-service)
@Import(PmsModuleConfiguration.class)
// Same scan as PmsModuleConfiguration, declared here too so the standalone bean registration order is unchanged
// (it overrides the @SpringBootApplication scan); PmsModuleConfigurationTest keeps the two declarations equal.
@ComponentScan(basePackages = {"io.mosip.pms.*","io.mosip.kernel.websub.api.config",
		"io.mosip.kernel.templatemanager.velocity.builder", "${mosip.auth.adapter.impl.basepackage}", "io.mosip.kernel.authcodeflowproxy.*"},excludeFilters = {
		@ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, value = AuthorizedRolesDto.class),
		@ComponentScan.Filter(type = FilterType.CUSTOM, classes = PmsModuleScanFilter.class) })
@EnableScheduling
@EnableAutoConfiguration(exclude = { DataSourceAutoConfiguration.class,
		DataSourceTransactionManagerAutoConfiguration.class, HibernateJpaAutoConfiguration.class },
		// kernel-core auto-configurations PMS does not use; their beans clash with PMS ones (MOSIP-45835)
		excludeName = {
			"io.mosip.kernel.idgenerator.vid.impl.VidGeneratorImpl",
			"io.mosip.kernel.idgenerator.vid.util.VidFilterUtils",
			"io.mosip.kernel.idgenerator.tokenid.impl.TokenIdGeneratorImpl",
			"io.mosip.kernel.idgenerator.machineid.impl.MachineIdGeneratorImpl",
			"io.mosip.kernel.idgenerator.regcenterid.impl.RegistrationCenterIdGeneratorImpl",
			"io.mosip.kernel.idgenerator.mispid.impl.MispIdGeneratorImpl",
			"io.mosip.kernel.licensekeygenerator.misp.impl.MISPLicenseKeyGeneratorImpl",
			"io.mosip.kernel.licensekeygenerator.misp.util.MISPLicenseKeyGeneratorUtil",
			"io.mosip.kernel.idgenerator.rid.impl.RidGeneratorImpl",
			"io.mosip.kernel.idvalidator.prid.impl.PridValidatorImpl",
			"io.mosip.kernel.idvalidator.rid.impl.RidValidatorImpl",
			"io.mosip.kernel.idvalidator.uin.impl.UinValidatorImpl",
			"io.mosip.kernel.idvalidator.vid.impl.VidValidatorImpl",
			"io.mosip.kernel.idvalidator.mispid.impl.MispIdValidatorImpl",
			"io.mosip.kernel.pdfgenerator.impl.PDFGeneratorImpl",
			"io.mosip.kernel.qrcode.generator.zxing.QrcodeGeneratorImpl",
			"io.mosip.kernel.transliteration.icu4j.impl.TransliterationImpl",
			"io.mosip.kernel.applicanttype.api.impl.ApplicantTypeImpl",
			"io.mosip.kernel.idobjectvalidator.config.IdObjectValidatorConfig" })
public class  PartnerManagementService {

	public static void main(String[] args) {
		SpringApplication.run(PartnerManagementService.class, args);
	}
}
