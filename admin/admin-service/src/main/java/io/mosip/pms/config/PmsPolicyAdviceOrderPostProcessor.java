package io.mosip.pms.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.ControllerAdvice;

/**
 * Keeps the policy error handler of PMS ({@code io.mosip.pms.policy.errorMessages.ApiExceptionHandler}) ahead of
 * every other controller advice, as in standalone PMS.
 * <p>
 * The policy handler and the kernel's {@code AuthAdapterExceptionHandler} and
 * {@code AuthCodeProxyExceptionHandler} are all {@code @Order(HIGHEST_PRECEDENCE)}. Spring keeps the
 * registration order of advices with the same order. In standalone PMS the policy handler was registered first
 * ({@code io.mosip.pms.*} led the main class scan). In admin-service the main class scan registers the kernel
 * handlers before the imported PMS scan, so they would answer authentication exceptions thrown by the policy
 * controllers with their own body instead of the policy one.
 * </p>
 * <p>
 * When an advice is registered before the policy handler, this post-processor re-registers every other advice, in
 * their own order, so they all come after it. The order among them, and so admin's and masterdata's error handling, does not change; the policy
 * handler is scoped to {@code io.mosip.pms.policy}. Loaded by {@link PmsModuleImportConfig} only. Rollback: remove
 * its {@code @Bean}.
 * </p>
 * <p>
 * Only advices registered from their own class (a component or an {@code @Import}) are moved. An advice declared by
 * a {@code @Bean} factory method, an advice behind a scoped proxy (its definition is the proxy factory bean) and an
 * advice whose class cannot be loaded keep their place. None exist in this application today.
 * </p>
 */
public class PmsPolicyAdviceOrderPostProcessor implements BeanDefinitionRegistryPostProcessor, BeanClassLoaderAware {

	/** Bean name of the policy error handler ({@code @RestControllerAdvice(name = ...)}). */
	public static final String POLICY_ADVICE_BEAN = "pmsPolicyApiExceptionHandler";

	private ClassLoader classLoader = ClassUtils.getDefaultClassLoader();

	@Override
	public void setBeanClassLoader(ClassLoader classLoader) {
		this.classLoader = classLoader;
	}

	@Override
	public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
		moveAdvicesBehindPolicyAdvice(registry, classLoader);
	}

	/**
	 * Re-registers every controller advice other than {@value #POLICY_ADVICE_BEAN}, keeping their order, when one of
	 * them is registered before it.
	 *
	 * @param registry    the bean definition registry
	 * @param classLoader the class loader of the bean classes
	 * @return the names of the advices moved, in their order
	 */
	public static List<String> moveAdvicesBehindPolicyAdvice(BeanDefinitionRegistry registry, ClassLoader classLoader) {
		List<String> moved = new ArrayList<>();
		if (!registry.containsBeanDefinition(POLICY_ADVICE_BEAN)) {
			return moved;
		}
		boolean policySeen = false;
		boolean anyBefore = false;
		for (String name : registry.getBeanDefinitionNames()) {
			if (POLICY_ADVICE_BEAN.equals(name)) {
				policySeen = true;
			} else if (isControllerAdvice(registry.getBeanDefinition(name), classLoader)) {
				moved.add(name);
				anyBefore |= !policySeen;
			}
		}
		if (!anyBefore) {
			return new ArrayList<>();
		}
		for (String name : moved) {
			BeanDefinition definition = registry.getBeanDefinition(name);
			registry.removeBeanDefinition(name);
			registry.registerBeanDefinition(name, definition);
		}
		return moved;
	}

	private static boolean isControllerAdvice(BeanDefinition definition, ClassLoader classLoader) {
		String className = definition.getBeanClassName();
		if (className == null || definition.getFactoryMethodName() != null
				|| !ClassUtils.isPresent(className, classLoader)) {
			return false;
		}
		return AnnotatedElementUtils.hasAnnotation(ClassUtils.resolveClassName(className, classLoader),
				ControllerAdvice.class);
	}
}
