package io.mosip.pms.config;

import java.util.List;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.mergedadmin.security.AudienceCheck;
import io.mosip.mergedadmin.security.ModuleAudienceGuardFilter;
import io.mosip.mergedadmin.security.ModuleAudiencePathRule;

/**
 * Per-path audience check for PMS embedded in admin-service (DESIGN security_advice, AC-4/AC-8).
 * <p>
 * {@link PmsSecurityEnvironmentPostProcessor} gives the kernel auth adapter the union of admin's
 * and PMS's allowed audiences. This filter runs right after the Spring Security chain (where the
 * adapter authenticated the request) and lets a path accept only the audiences its standalone
 * service accepted: PMS paths the PMS list, every other path admin's list. The check is the
 * adapter's ({@code ValidateTokenHelper#validateAudience}): an {@code aud} entry in the list, else
 * {@code azp} in the list; skipped when that service's {@code auth.server.admin.audience.claim.validate}
 * is {@code false}. The claims are those of the token the adapter verified and authenticated: the token of the
 * {@link AuthUserDetails} principal it put in the security context. A request cookie is never read here.
 * </p>
 * <p>
 * A rejected request gets the adapter's authentication failure, byte for byte apart from the
 * time: 401, {@code application/json;charset=UTF-8}, {@code KER-ATH-401 Authentication Failed}
 * in a kernel {@link ResponseWrapper}.
 * </p>
 * <p>
 * The check itself is the module-neutral {@link ModuleAudienceGuardFilter} (HOTLIST-INTO-ADMIN, ADR-HTL-6) with one
 * rule, PMS's; this class keeps PMS's constructor and constants. It is registered as {@code pmsAudienceGuardFilter}
 * only while PMS is the only module with an audience guard ({@link PmsServiceModuleConfig}).
 * </p>
 */
public class PmsAudienceGuardFilter extends ModuleAudienceGuardFilter {

	/** Error code of the adapter's authentication failure ({@code AuthAdapterErrorCode.UNAUTHORIZED}). */
	static final String UNAUTHORIZED_CODE = ModuleAudienceGuardFilter.UNAUTHORIZED_CODE;

	/** Message of the adapter's authentication failure. */
	static final String UNAUTHORIZED_MESSAGE = ModuleAudienceGuardFilter.UNAUTHORIZED_MESSAGE;

	/**
	 * @param pmsPathPrefixes the PMS path prefixes
	 * @param pmsRule         the audiences PMS paths accept
	 * @param adminRule       the audiences every other path accepts
	 */
	public PmsAudienceGuardFilter(List<String> pmsPathPrefixes, AudienceRule pmsRule, AudienceRule adminRule) {
		super(List.of(new ModuleAudiencePathRule(pmsPathPrefixes, pmsRule)), adminRule);
	}

	/**
	 * The audiences one service accepts; the check is {@link AudienceCheck#accepts}.
	 *
	 * @param validate whether the audience is checked
	 *                 ({@code auth.server.admin.audience.claim.validate})
	 * @param allowed  the allowed audiences ({@code auth.server.admin.allowed.audience})
	 */
	public record AudienceRule(boolean validate, List<String> allowed) implements AudienceCheck {

		public AudienceRule {
			allowed = List.copyOf(allowed);
		}
	}
}
