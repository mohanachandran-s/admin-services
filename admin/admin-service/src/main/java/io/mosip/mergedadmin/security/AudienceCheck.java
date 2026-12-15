package io.mosip.mergedadmin.security;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The audiences one module accepts, checked as the kernel auth adapter checks them
 * ({@code ValidateTokenHelper#validateAudience}): an {@code aud} entry in the list, else {@code azp} in the list.
 */
public interface AudienceCheck {

	/** @return whether the audience is checked ({@code auth.server.admin.audience.claim.validate}) */
	boolean validate();

	/** @return the allowed audiences */
	List<String> allowed();

	/**
	 * @param claims the token payload, or {@code null} when there is none
	 * @return {@code true} when an {@code aud} entry is allowed, else when {@code azp} is allowed
	 */
	default boolean accepts(JsonNode claims) {
		if (claims == null) {
			return false;
		}
		List<String> audience = new ArrayList<>();
		JsonNode aud = claims.path("aud");
		if (aud.isArray()) {
			aud.forEach(entry -> audience.add(entry.asText()));
		} else if (aud.isTextual()) {
			audience.add(aud.asText());
		}
		if (audience.stream().anyMatch(allowed()::contains)) {
			return true;
		}
		JsonNode azp = claims.path("azp");
		return azp.isTextual() && allowed().contains(azp.asText());
	}

	/**
	 * @param validate whether the audience is checked
	 * @param allowed  the allowed audiences
	 * @return a check of these values
	 */
	static AudienceCheck of(boolean validate, List<String> allowed) {
		return new AllowedAudience(validate, allowed);
	}

	/** A plain {@link AudienceCheck}. */
	record AllowedAudience(boolean validate, List<String> allowed) implements AudienceCheck {

		public AllowedAudience {
			allowed = List.copyOf(allowed);
		}
	}
}
