package io.mosip.pms.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.UrlPathHelper;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.exception.ServiceError;
import io.mosip.kernel.core.http.ResponseWrapper;
import io.mosip.kernel.core.util.DateUtils2;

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
 * {@link AuthUserDetails} principal it put in the security context. A request cookie is never read here, because a
 * client can send several {@code Authorization} cookies and the adapter verifies only one of them. The path is
 * the decoded path within the application ({@link UrlPathHelper}), the one the request is routed by, so an encoded
 * prefix such as {@code /v1/%70artnermanager} counts as a PMS path.
 * </p>
 * <p>
 * A rejected request gets the adapter's authentication failure, byte for byte apart from the
 * time: 401, {@code application/json;charset=UTF-8}, {@code KER-ATH-401 Authentication Failed}
 * in a kernel {@link ResponseWrapper} (with {@code id}/{@code version} of a cached request body,
 * as the adapter does). Requests that are not authenticated (no-auth paths) pass unchanged; a
 * wrong role is not checked here, it stays with each service's method security and advice.
 * </p>
 */
public class PmsAudienceGuardFilter extends OncePerRequestFilter {

	private static final Logger LOGGER = LoggerFactory.getLogger(PmsAudienceGuardFilter.class);

	/** Error code of the adapter's authentication failure ({@code AuthAdapterErrorCode.UNAUTHORIZED}). */
	static final String UNAUTHORIZED_CODE = "KER-ATH-401";

	/** Message of the adapter's authentication failure. */
	static final String UNAUTHORIZED_MESSAGE = "Authentication Failed";

	private final List<String> pmsPathPrefixes;

	private final AudienceRule pmsRule;

	private final AudienceRule adminRule;

	private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();

	/**
	 * @param pmsPathPrefixes the PMS path prefixes
	 * @param pmsRule         the audiences PMS paths accept
	 * @param adminRule       the audiences every other path accepts
	 */
	public PmsAudienceGuardFilter(List<String> pmsPathPrefixes, AudienceRule pmsRule, AudienceRule adminRule) {
		this.pmsPathPrefixes = List.copyOf(pmsPathPrefixes);
		this.pmsRule = pmsRule;
		this.adminRule = adminRule;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()
				|| authentication instanceof AnonymousAuthenticationToken) {
			chain.doFilter(request, response);
			return;
		}
		AudienceRule rule = isPmsPath(request) ? pmsRule : adminRule;
		if (!rule.validate() || rule.accepts(claims(authentication))) {
			chain.doFilter(request, response);
			return;
		}
		LOGGER.error("Token audience is not allowed for {}", request.getRequestURI());
		sendAuthenticationFailure(request, response);
	}

	private boolean isPmsPath(HttpServletRequest request) {
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		for (String prefix : pmsPathPrefixes) {
			if (path.equals(prefix) || path.startsWith(prefix + "/")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The payload of the token the adapter authenticated, or {@code null} when the principal is not the adapter's or
	 * its token cannot be read.
	 */
	private JsonNode claims(Authentication authentication) {
		if (authentication.getPrincipal() instanceof AuthUserDetails details && details.getToken() != null) {
			return payload(details.getToken());
		}
		return null;
	}

	private JsonNode payload(String token) {
		String[] parts = token.split("\\.");
		if (parts.length < 2) {
			return null;
		}
		try {
			return mapper.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
		} catch (IllegalArgumentException | JacksonException e) {
			LOGGER.error("Token payload cannot be read: {}", e.getMessage());
			return null;
		}
	}

	/** The adapter's {@code AuthFilter#sendAuthenticationFailure}. */
	private void sendAuthenticationFailure(HttpServletRequest request, HttpServletResponse response)
			throws IOException {
		ResponseWrapper<ServiceError> body = new ResponseWrapper<>();
		body.setResponsetime(DateUtils2.getUTCCurrentDateTime());
		if (request instanceof ContentCachingRequestWrapper cached) {
			String content = new String(cached.getContentAsByteArray());
			if (!content.isEmpty()) {
				JsonNode node = mapper.readTree(content);
				body.setId(node.path("id").asText());
				body.setVersion(node.path("version").asText());
			}
		}
		body.getErrors().add(new ServiceError(UNAUTHORIZED_CODE, UNAUTHORIZED_MESSAGE));
		response.setStatus(HttpStatus.UNAUTHORIZED.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write(mapper.writeValueAsString(body));
	}

	/**
	 * The audiences one service accepts.
	 *
	 * @param validate whether the audience is checked
	 *                 ({@code auth.server.admin.audience.claim.validate})
	 * @param allowed  the allowed audiences ({@code auth.server.admin.allowed.audience})
	 */
	public record AudienceRule(boolean validate, List<String> allowed) {

		public AudienceRule {
			allowed = List.copyOf(allowed);
		}

		/** The adapter's check: an {@code aud} entry allowed, else {@code azp} allowed. */
		boolean accepts(JsonNode claims) {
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
			if (audience.stream().anyMatch(allowed::contains)) {
				return true;
			}
			JsonNode azp = claims.path("azp");
			return azp.isTextual() && allowed.contains(azp.asText());
		}
	}
}
