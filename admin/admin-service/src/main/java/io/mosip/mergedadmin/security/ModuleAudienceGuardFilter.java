package io.mosip.mergedadmin.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
 * Per-path audience check of the embedded modules (DESIGN section 4a.3, ADR-HTL-6).
 * <p>
 * The module security post-processors give the kernel auth adapter the union of every module's allowed audiences.
 * This filter runs right after the Spring Security chain (where the adapter authenticated the request) and lets a
 * path accept only the audiences of the module that owns it: the {@link ModuleAudiencePathRule} with the longest
 * matching prefix, else the default (admin's) check. The check is the adapter's ({@link AudienceCheck}); skipped
 * when that check's switch is off. The claims are those of the token the adapter verified: the token of the
 * {@link AuthUserDetails} principal it put in the security context; a request cookie is never read here. The path is
 * the decoded path within the application ({@link UrlPathHelper}), so an encoded prefix counts as the module's.
 * </p>
 * <p>
 * Without any module rule the filter passes every request through untouched and does not read the principal.
 * A rejected request gets the adapter's authentication failure, byte for byte apart from the time: 401,
 * {@code application/json;charset=UTF-8}, {@code KER-ATH-401 Authentication Failed} in a kernel
 * {@link ResponseWrapper} (with {@code id}/{@code version} of a cached request body, as the adapter does). Requests
 * that are not authenticated (no-auth paths) pass unchanged; a wrong role stays with each module's method security.
 * </p>
 * <p>
 * Not a component: {@link ModuleAudienceGuardConfig} registers it.
 * </p>
 */
public class ModuleAudienceGuardFilter extends OncePerRequestFilter {

	private static final Logger LOGGER = LoggerFactory.getLogger(ModuleAudienceGuardFilter.class);

	/** Error code of the adapter's authentication failure ({@code AuthAdapterErrorCode.UNAUTHORIZED}). */
	public static final String UNAUTHORIZED_CODE = "KER-ATH-401";

	/** Message of the adapter's authentication failure. */
	public static final String UNAUTHORIZED_MESSAGE = "Authentication Failed";

	/** Name of the default (admin's) rule in the log. */
	static final String DEFAULT_RULE = "the default (admin) paths";

	private final List<ModuleAudiencePathRule> rules;

	private final AudienceCheck defaultCheck;

	private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();

	/**
	 * @param rules        the module rules
	 * @param defaultCheck the audiences every other path accepts
	 */
	public ModuleAudienceGuardFilter(List<ModuleAudiencePathRule> rules, AudienceCheck defaultCheck) {
		this.rules = List.copyOf(rules);
		this.defaultCheck = defaultCheck;
	}

	/** @return the module rules, in the order given */
	public List<ModuleAudiencePathRule> getRules() {
		return rules;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (rules.isEmpty()) {
			chain.doFilter(request, response);
			return;
		}
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()
				|| authentication instanceof AnonymousAuthenticationToken) {
			chain.doFilter(request, response);
			return;
		}
		Match match = match(UrlPathHelper.defaultInstance.getPathWithinApplication(request));
		if (!match.check().validate() || match.check().accepts(claims(authentication))) {
			chain.doFilter(request, response);
			return;
		}
		// The rule's prefix only, never the request path: that can carry an id (SEC-1).
		LOGGER.error("Token audience is not allowed by the audience rule of {}", match.rule());
		sendAuthenticationFailure(request, response);
	}

	/** The rule that decides a path: its name in the log (its prefix) and its check. */
	private record Match(String rule, AudienceCheck check) {
	}

	/** The rule with the longest prefix matching {@code path}, else the default check. */
	private Match match(String path) {
		Match match = new Match(DEFAULT_RULE, defaultCheck);
		int longest = -1;
		for (ModuleAudiencePathRule rule : rules) {
			for (String prefix : rule.pathPrefixes()) {
				if (prefix.length() > longest && (path.equals(prefix) || path.startsWith(prefix + "/"))) {
					match = new Match(prefix, rule.check());
					longest = prefix.length();
				}
			}
		}
		return match;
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
}
