package io.mosip.mergedadmin.security;

import java.util.List;

/**
 * A module's audience rule: requests under one of its path prefixes accept only the audiences of {@code check}.
 * A module declares it as a bean; {@link ModuleAudienceGuardConfig} collects every one.
 *
 * @param pathPrefixes the module's path prefixes (a prefix matches itself and the paths below it)
 * @param check        the audiences the module accepts
 */
public record ModuleAudiencePathRule(List<String> pathPrefixes, AudienceCheck check) {

	public ModuleAudiencePathRule {
		pathPrefixes = List.copyOf(pathPrefixes);
	}
}
