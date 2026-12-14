package io.mosip.pms.config;

import java.util.Map;

import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Serves the kernel {@code LoginController} of the PMS login child context ({@link PmsLoginContextConfig})
 * under the partner prefix (default {@code /v1/partnermanager}): {@code /login/{redirectURI}},
 * {@code /login/v2/{redirectURI}}, {@code /login-redirect/{redirectURI}}, {@code /logout/user} and
 * {@code /authorize/admin/validateToken}, the paths standalone PMS served under its context path.
 * <p>
 * It maps that one controller instance and nothing else (no bean of the main context is scanned), with
 * the path matching and content negotiation of the main {@code requestMappingHandlerMapping}, one order
 * before it. Exceptions of the controller go to the main context's handlers, as for admin's login.
 */
public class PmsLoginHandlerMapping extends RequestMappingHandlerMapping {

	private final Object loginController;

	/**
	 * @param loginController the kernel LoginController of the child context
	 * @param partnerPrefix   the partner path prefix
	 */
	public PmsLoginHandlerMapping(Object loginController, String partnerPrefix) {
		this.loginController = loginController;
		setPathPrefixes(Map.of(partnerPrefix, HandlerTypePredicate.forAssignableType(loginController.getClass())));
	}

	/**
	 * Takes the path matching, content negotiation and order of the main mapping.
	 *
	 * @param main the main {@code requestMappingHandlerMapping}
	 */
	void configureLike(RequestMappingHandlerMapping main) {
		if (main.getPatternParser() != null) {
			setPatternParser(main.getPatternParser());
		} else {
			setPathMatcher(main.getPathMatcher());
			setUrlPathHelper(main.getUrlPathHelper());
		}
		setContentNegotiationManager(main.getContentNegotiationManager());
		setOrder(main.getOrder() - 1);
	}

	@Override
	protected void initHandlerMethods() {
		detectHandlerMethods(loginController);
		handlerMethodsInitialized(getHandlerMethods());
	}

	@Override
	protected boolean isHandler(Class<?> beanType) {
		return false;
	}
}
