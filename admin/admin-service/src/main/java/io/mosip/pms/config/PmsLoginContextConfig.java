package io.mosip.pms.config;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.DependencyDescriptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.kernel.authcodeflowproxy.api.controller.LoginController;
import io.mosip.kernel.authcodeflowproxy.api.exception.AuthCodeProxyExceptionHandler;
import io.mosip.kernel.authcodeflowproxy.api.service.impl.LoginServiceImpl;
import io.mosip.kernel.authcodeflowproxy.api.validator.ValidateTokenUtil;

/**
 * The PMS login (DESIGN ADR-PMS-1, risk C2): a child context {@value #PMS_LOGIN_CONTEXT} that holds its
 * own kernel {@code LoginController}, {@code LoginServiceImpl} and {@code ValidateTokenUtil}, with
 * {@link PmsCodeEnvironment} as its environment, so the PMS login reads the PMS client id and secret, redirect
 * URI, cookie settings and {@code mosip.iam.*} as standalone PMS does. {@link PmsLoginHandlerMapping} serves
 * that controller under the partner prefix, and {@link #pmsLoginExceptionResolver} answers its errors ({@code /v1/partnermanager/login/**}, {@code login/v2/**},
 * {@code login-redirect/**}, {@code logout/user}, {@code authorize/admin/validateToken}); admin's own
 * {@code LoginController} stays on {@code /v1/admin} ({@code AdminServiceModuleConfig}).
 * <p>
 * The main context is the parent of the child's bean factory only, not of the child context: the child's
 * events never reach the main context's listeners, and the main environment is not merged into the child's.
 * In the child, {@link RestTemplate} and {@link ObjectMapper} are resolved from the child's own beans only
 * ({@link PmsLoginBeanFactory}): {@code restTemplate} is PMS's {@code authRestTemplate} and
 * {@code selfTokenRestTemplate} is {@code pmsSelfTokenRestTemplate} (else the main context's
 * {@code selfTokenRestTemplate}), as standalone PMS injects them in {@code LoginServiceImpl}; {@code objectMapper}
 * is {@code pmsObjectMapper} when it exists. Other dependencies ({@code AntPathMatcher}) come from the main
 * context, as for admin's login.
 * <p>
 * Imported only by {@link PmsModuleImportConfig}, so it follows that switch; deliberately not a scanned
 * {@code @Configuration}.
 */
public class PmsLoginContextConfig {

	/** Bean name of the holder of the PMS login child context. */
	public static final String PMS_LOGIN_CONTEXT = "pmsLoginContext";

	/** Kernel authcodeflowproxy classes the child context holds. */
	static final List<Class<?>> LOGIN_CLASSES = List.of(LoginController.class, LoginServiceImpl.class,
			ValidateTokenUtil.class, AuthCodeProxyExceptionHandler.class);

	/** Bean name of the kernel LoginController in the child context. */
	static final String LOGIN_CONTROLLER = "loginController";

	static final String SELF_TOKEN_REST_TEMPLATE = "selfTokenRestTemplate";

	@Bean(name = PMS_LOGIN_CONTEXT, destroyMethod = "close")
	public PmsLoginContext pmsLoginContext(ConfigurableApplicationContext applicationContext) {
		return new PmsLoginContext(createLoginContext(applicationContext));
	}

	@Bean
	public PmsLoginHandlerMapping pmsLoginHandlerMapping(PmsLoginContext pmsLoginContext,
			PmsApiPathConfig pmsApiPathConfig,
			@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping requestMappingHandlerMapping) {
		PmsLoginHandlerMapping mapping = new PmsLoginHandlerMapping(pmsLoginContext.getLoginController(),
				pmsApiPathConfig.getPartnerPathPrefix());
		mapping.configureLike(requestMappingHandlerMapping);
		// springdoc documents a handler of the main context's controllers only: the child's LoginController is
		// added, so the PMS partner group documents the PMS login as standalone PMS did (the ungrouped
		// api-docs and admin's group leave the partner prefix out)
		SpringDocUtils.getConfig().addRestControllers(LoginController.class);
		return mapping;
	}

	/**
	 * Error answers of the PMS login as in standalone PMS (golden {@code login-pm}: 200, KER-ACP-010): the
	 * kernel {@code AuthCodeProxyExceptionHandler} of the child context, for the child's controller only and
	 * ahead of the main resolvers. Without it admin's {@code ApiExceptionHandler}, scoped to the
	 * authcodeflowproxy package for admin's login, would answer the PMS login too. An exception that handler
	 * does not handle goes on to the main resolvers.
	 *
	 * @param pmsLoginContext             the child context holder
	 * @param requestMappingHandlerAdapter the main adapter (message converters, content negotiation)
	 * @param requestMappingHandlerMapping the main mapping (order)
	 * @return the resolver
	 */
	@Bean
	public PmsLoginExceptionResolver pmsLoginExceptionResolver(PmsLoginContext pmsLoginContext,
			@Qualifier("requestMappingHandlerAdapter") RequestMappingHandlerAdapter requestMappingHandlerAdapter,
			@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping requestMappingHandlerMapping) {
		PmsLoginExceptionResolver resolver = new PmsLoginExceptionResolver(pmsLoginContext.getContext());
		resolver.setMessageConverters(requestMappingHandlerAdapter.getMessageConverters());
		resolver.setContentNegotiationManager(requestMappingHandlerMapping.getContentNegotiationManager());
		resolver.setMappedHandlers(Set.of(pmsLoginContext.getLoginController()));
		resolver.setOrder(Ordered.HIGHEST_PRECEDENCE);
		return resolver;
	}

	/**
	 * Builds and refreshes the child context.
	 *
	 * @param main the main application context
	 * @return the refreshed child context
	 */
	static AnnotationConfigApplicationContext createLoginContext(ConfigurableApplicationContext main) {
		PmsLoginBeanFactory beanFactory = new PmsLoginBeanFactory();
		beanFactory.setParentBeanFactory(main.getBeanFactory());
		AnnotationConfigApplicationContext child = new AnnotationConfigApplicationContext(beanFactory);
		child.setId(PMS_LOGIN_CONTEXT);
		child.setClassLoader(main.getClassLoader());
		ConfigurableEnvironment environment = loginEnvironment(main.getEnvironment());
		child.setEnvironment(environment);
		// @Value placeholders resolved as in standalone PMS (Boot's PropertyPlaceholderAutoConfiguration)
		child.registerBean(PropertySourcesPlaceholderConfigurer.class);
		child.registerBean(PmsLoginBeanFactory.REST_TEMPLATE, RestTemplate.class,
				() -> main.getBean(AuthRestTemplateConfig.AUTH_REST_TEMPLATE, RestTemplate.class));
		String selfToken = main.containsBean(PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE)
				? PmsSelfTokenConfig.PMS_SELF_TOKEN_REST_TEMPLATE
				: SELF_TOKEN_REST_TEMPLATE;
		if (main.containsBean(selfToken)) {
			child.registerBean(SELF_TOKEN_REST_TEMPLATE, RestTemplate.class,
					() -> main.getBean(selfToken, RestTemplate.class));
		}
		if (main.containsBean(PmsJacksonConfig.PMS_OBJECT_MAPPER)) {
			child.registerBean(PmsLoginBeanFactory.OBJECT_MAPPER, ObjectMapper.class,
					() -> main.getBean(PmsJacksonConfig.PMS_OBJECT_MAPPER, ObjectMapper.class));
		}
		for (Class<?> type : LOGIN_CLASSES) {
			child.registerBean(beanName(type), type);
		}
		child.refresh();
		return child;
	}

	/**
	 * The environment of the child: a PMS view of the main environment ({@link PmsCodeEnvironment}), with Boot's
	 * relaxed names as in standalone PMS (for example {@code mosip.iam.module.clientID} for
	 * {@code mosip.iam.module.clientid}).
	 * An unresolvable placeholder (for example a missing client-secret environment variable) fails the refresh of
	 * the child, as it fails the startup of standalone PMS.
	 *
	 * @param host the main environment
	 * @return the child environment
	 */
	static ConfigurableEnvironment loginEnvironment(ConfigurableEnvironment host) {
		PmsCodeEnvironment environment = PmsCodeEnvironment.of(host);
		if (environment == null) {
			throw new IllegalStateException("No " + PmsCodeEnvironment.PREFIX
					+ " setting is present: the PMS login cannot read the PMS configuration");
		}
		return environment;
	}

	private static String beanName(Class<?> type) {
		String simpleName = type.getSimpleName();
		return Character.toLowerCase(simpleName.charAt(0)) + simpleName.substring(1);
	}

	/**
	 * Holder of the child context, so that the main context never sees a second {@code ApplicationContext}
	 * bean. Closed with the main context.
	 */
	public static final class PmsLoginContext implements AutoCloseable {

		private final AnnotationConfigApplicationContext context;

		PmsLoginContext(AnnotationConfigApplicationContext context) {
			this.context = context;
		}

		/**
		 * @return the child context
		 */
		public ConfigurableApplicationContext getContext() {
			return context;
		}

		/**
		 * @return the kernel LoginController of the child context
		 */
		public Object getLoginController() {
			return context.getBean(LOGIN_CONTROLLER);
		}

		@Override
		public void close() {
			context.close();
		}
	}

	/**
	 * Exception resolver that finds its advice in the child context: the main context's
	 * {@code setApplicationContext} call (the bean is in the main context) is ignored.
	 */
	public static final class PmsLoginExceptionResolver extends ExceptionHandlerExceptionResolver {

		PmsLoginExceptionResolver(ApplicationContext loginContext) {
			super.setApplicationContext(loginContext);
		}

		@Override
		public void setApplicationContext(ApplicationContext applicationContext) {
			// keeps the PMS login context set in the constructor
		}
	}

	/**
	 * Bean factory of the child: injection of a {@link RestTemplate} or {@link ObjectMapper} considers the
	 * child's own beans only, so a primary bean of the main context never replaces them.
	 */
	static final class PmsLoginBeanFactory extends DefaultListableBeanFactory {

		static final String REST_TEMPLATE = "restTemplate";

		static final String OBJECT_MAPPER = "objectMapper";

		@Override
		protected Map<String, Object> findAutowireCandidates(String beanName, Class<?> requiredType,
				DependencyDescriptor descriptor) {
			Map<String, Object> candidates = super.findAutowireCandidates(beanName, requiredType, descriptor);
			if (isLocalOnly(requiredType) && candidates.keySet().stream().anyMatch(this::containsBeanDefinition)) {
				candidates.keySet().removeIf(name -> !containsBeanDefinition(name));
			}
			return candidates;
		}

		private static boolean isLocalOnly(Class<?> type) {
			return RestTemplate.class.isAssignableFrom(type) || ObjectMapper.class.isAssignableFrom(type);
		}
	}
}
