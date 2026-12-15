package io.mosip.mergedadmin.security;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.ConfigurationCondition;

/**
 * Registration of the module audience guard (DESIGN section 4a.4, ADR-HTL-6, R3-C3).
 * <p>
 * Active only when a module's security post-processor ran and switched its guard on ({@value #PMS_GUARD} or
 * {@value #HOTLIST_GUARD} is {@code true}); with both off there is no guard, so contexts with mock principals keep
 * working (F1). One filter is registered in every state, at {@code spring.security.filter.order + 1}:
 * </p>
 * <ul>
 * <li>only the PMS guard on: PMS's own {@code pmsAudienceGuardFilter} ({@code PmsServiceModuleConfig}), unchanged;
 * this class adds nothing;</li>
 * <li>the hotlist guard on: {@link #moduleAudienceGuardFilter}, a {@link ModuleAudienceGuardFilter} with every
 * {@link ModuleAudiencePathRule} bean (PMS's too when its guard is on), and admin's rule for every other path.</li>
 * </ul>
 * <p>
 * Admin's rule reads the audience captured by {@link AdminAudienceCapture}, falling back to the keys PMS published
 * before the capture existed ({@value #PMS_ADMIN_AUDIENCE}, R3-C2).
 * </p>
 * <p>
 * Deliberately not a {@code @Configuration}: {@code io.mosip.mergedadmin} is component-scanned, and this class must
 * load only through the {@code @Import} of a module ({@code PmsModuleImportConfig}, {@code HotlistModuleImportConfig},
 * R3-C1).
 * </p>
 */
@Conditional(ModuleAudienceGuardConfig.AnyGuardOn.class)
public class ModuleAudienceGuardConfig {

	/** Written {@code true} by the PMS security post-processor. */
	public static final String PMS_GUARD = "mosip.admin.pms.security.audience-guard";

	/** Written {@code true} by the hotlist security post-processor. */
	public static final String HOTLIST_GUARD = "mosip.admin.hotlist.security.audience-guard";

	/** Admin's audience as the PMS post-processor publishes it (R3-C2 fallback). */
	public static final String PMS_ADMIN_AUDIENCE = "mosip.admin.pms.security.admin-audience";

	/** Admin's audience switch as the PMS post-processor publishes it (R3-C2 fallback). */
	public static final String PMS_ADMIN_AUDIENCE_VALIDATE = "mosip.admin.pms.security.admin-audience-validate";

	/** Name of the registration built when the hotlist guard is on. */
	public static final String FILTER_BEAN = "moduleAudienceGuardFilter";

	/**
	 * The guard with every module rule, when the hotlist guard is on.
	 *
	 * @param rules               the module rules
	 * @param securityFilterOrder the order of the Spring Security filter chain
	 * @param adminValidate       admin's audience check switch
	 * @param adminAudience       admin's allowed audience
	 * @return the filter registration
	 */
	@Bean(FILTER_BEAN)
	@ConditionalOnProperty(name = HOTLIST_GUARD, havingValue = "true")
	public FilterRegistrationBean<ModuleAudienceGuardFilter> moduleAudienceGuardFilter(
			ObjectProvider<ModuleAudiencePathRule> rules,
			@Value("${spring.security.filter.order:-100}") int securityFilterOrder,
			@Value("${" + AdminAudienceCapture.ADMIN_AUDIENCE_VALIDATE + ":${" + PMS_ADMIN_AUDIENCE_VALIDATE
					+ ":true}}") boolean adminValidate,
			@Value("${" + AdminAudienceCapture.ADMIN_AUDIENCE + ":${" + PMS_ADMIN_AUDIENCE + ":}}") List<String> adminAudience) {
		ModuleAudienceGuardFilter filter = new ModuleAudienceGuardFilter(rules.orderedStream().toList(),
				AudienceCheck.of(adminValidate, adminAudience));
		FilterRegistrationBean<ModuleAudienceGuardFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setOrder(securityFilterOrder + 1);
		return registration;
	}

	/** {@value #PMS_GUARD} or {@value #HOTLIST_GUARD} is {@code true}. */
	static class AnyGuardOn extends AnyNestedCondition {

		AnyGuardOn() {
			super(ConfigurationCondition.ConfigurationPhase.REGISTER_BEAN);
		}

		@ConditionalOnProperty(name = PMS_GUARD, havingValue = "true")
		static class PmsGuardOn {
		}

		@ConditionalOnProperty(name = HOTLIST_GUARD, havingValue = "true")
		static class HotlistGuardOn {
		}
	}
}
