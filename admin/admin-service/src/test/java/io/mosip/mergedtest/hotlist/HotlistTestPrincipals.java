package io.mosip.mergedtest.hotlist;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.authmanager.authadapter.model.MosipUserDto;

/**
 * The adapter's principal ({@link AuthUserDetails}) with a JWT payload of a given audience and given roles, as the
 * module audience guard reads it (batch D). {@code @WithMockUser} carries no token.
 */
final class HotlistTestPrincipals {

	static final String HOTLIST_CLIENT = "mosip-hotlist-client";

	static final String ADMIN_CLIENT = "mosip-admin-client";

	private HotlistTestPrincipals() {
	}

	/**
	 * @param audience the {@code aud} claim
	 * @param roles    the roles, without {@code ROLE_}
	 * @return the authentication the adapter would put in the security context
	 */
	static Authentication as(String audience, String... roles) {
		String token = base64("{\"alg\":\"RS256\"}") + "." + base64("{\"sub\":\"user\",\"aud\":\"" + audience + "\"}")
				+ ".signature";
		MosipUserDto user = new MosipUserDto();
		user.setUserId("global-admin");
		user.setRole(String.join(",", roles));
		return new UsernamePasswordAuthenticationToken(new AuthUserDetails(user, token), token, AuthorityUtils
				.createAuthorityList(Arrays.stream(roles).map(role -> "ROLE_" + role).toArray(String[]::new)));
	}

	private static String base64(String value) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}
}
