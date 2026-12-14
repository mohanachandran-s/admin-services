/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.pms.test.support;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Marks the application class of a test context that runs PMS without admin (CONFIG_DESIGN section 7.2). Such a
 * context reads the same {@code application.properties} as admin's tests, and PMS code reads {@code pms.<key>} before
 * {@code <key>} as in production. Spring Boot itself reads only {@code <key>}, which is admin's value in that file, so
 * {@link PostProcessor} puts the values of a PMS-only application above it.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface PmsTestEnvironment {

	/**
	 * Registered in {@code META-INF/spring.factories} of the test resources. Runs before Boot reads
	 * {@code application.properties}, so that these values rank above the file and, as the file itself, below the
	 * test's own properties, system properties and environment variables.
	 */
	class PostProcessor implements EnvironmentPostProcessor, Ordered {

		/** Name of the property source this post-processor adds. */
		static final String SOURCE_NAME = "pmsTestEnvironment";

		private static final String NOTIFICATION_TIMESTAMP_ROLES = "AUTH_PARTNER,ABIS_PARTNER,SDK_PARTNER,"
				+ "DEVICE_PROVIDER,FTM_PROVIDER,CREDENTIAL_PARTNER,PARTNER_ADMIN,ONLINE_VERIFICATION_PARTNER,"
				+ "POLICYMANAGER";

		/** Same list as {@code excludeName} of {@code io.mosip.pms.service.PartnerManagementService}. */
		private static final String[] KERNEL_AUTO_CONFIGURATIONS_NOT_USED = {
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
				"io.mosip.kernel.idobjectvalidator.config.IdObjectValidatorConfig" };

		@Override
		public int getOrder() {
			return ConfigDataEnvironmentPostProcessor.ORDER - 1;
		}

		@Override
		public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
			boolean marked = application.getAllSources().stream().anyMatch(source -> source instanceof Class<?> type
					&& AnnotatedElementUtils.isAnnotated(type, PmsTestEnvironment.class));
			if (marked) {
				environment.getPropertySources().addLast(new MapPropertySource(SOURCE_NAME, values()));
			}
		}

		private static Map<String, Object> values() {
			Map<String, Object> values = new LinkedHashMap<>();
			// PMS's own settings of Spring Boot and springdoc
			values.put("spring.autoconfigure.exclude", String.join(",", KERNEL_AUTO_CONFIGURATIONS_NOT_USED));
			values.put("management.endpoints.web.base-path", "/v1/partnermanager/actuator");
			values.put("springdoc.api-docs.path", "/v1/partnermanager/v3/api-docs");
			values.put("springdoc.swagger-ui.path", "/v1/partnermanager/swagger-ui.html");
			values.put("openapi.info.title", "Partner Management Services API documentation");
			values.put("openapi.info.description", "Partner Management Services API documentation");
			values.put("spring.main.allow-bean-definition-overriding", "true");
			values.put("spring.main.log-startup-info", "false");

			// PMS settings the tests expect with another value than the application's
			values.put("mosip.role.pms.putnotificationseentimestamp", NOTIFICATION_TIMESTAMP_ROLES);
			values.put("mosip.role.pms.getnotificationseentimestamp", NOTIFICATION_TIMESTAMP_ROLES);
			values.put("pmp.partner.original.certificate.get.rest.uri",
					"https://localhost/v1/keymanager/getPartnerSignedCertificate/{partnerCertId}");

			// admin's settings of the file undone: the defaults of Spring Boot, as PMS alone does not set them
			values.put("spring.application.name", "partner-management");
			values.put("mosip.admin.module.pms.enabled", "true");
			// schema.sql and data.sql of the test resources are for admin
			values.put("spring.sql.init.mode", "never");
			values.put("spring.mvc.servlet.path", "/");
			values.put("server.servlet.context-path", "");
			values.put("management.endpoints.web.exposure.include", "health");
			values.put("springdoc.swagger-ui.disable-swagger-default-url", "false");
			values.put("spring.cache.type", "simple");
			values.put("spring.mvc.pathmatch.matching-strategy", "path_pattern_parser");
			values.put("logging.level.web", "OFF");
			values.put("logging.level.org.springframework.web", "OFF");
			return values;
		}
	}
}
