package io.mosip.hotlist.config;

import java.io.IOException;
import java.util.Set;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;

/**
 * The exclude filter of the hotlist module scan ({@link HotlistModuleConfiguration}), modelled on
 * {@code PmsModuleScanFilter}.
 * <p>
 * It excludes the merged-only wiring listed in {@link #MERGED_WIRING} (with their nested classes): it lives in
 * {@code io.mosip.hotlist.config} but is loaded only through {@link HotlistModuleImportConfig}'s {@code @Import},
 * so the module scan must not register it a second time. The {@link TypeExcludeFilter} is composed, not extended:
 * Boot's filter only consults the registered {@code TypeExcludeFilter} beans when its runtime class is exactly
 * {@code TypeExcludeFilter}.
 */
public class HotlistModuleScanFilter implements TypeFilter, BeanFactoryAware {

	/** The merged-only hotlist wiring: loaded by {@code @Import}, never by the module scan. */
	public static final Set<String> MERGED_WIRING = Set.of(HotlistModuleImportConfig.class.getName(),
			HotlistModuleConfiguration.class.getName(), HotlistServiceModuleConfig.class.getName(),
			HotlistDataSourceConfig.class.getName(), HotlistSwaggerConfig.class.getName(),
			HotlistJacksonConfig.class.getName());

	private final TypeExcludeFilter typeExcludeFilter = new TypeExcludeFilter();

	@Override
	public void setBeanFactory(BeanFactory beanFactory) {
		typeExcludeFilter.setBeanFactory(beanFactory);
	}

	@Override
	public boolean match(MetadataReader metadataReader, MetadataReaderFactory metadataReaderFactory)
			throws IOException {
		if (isMergedWiring(metadataReader.getClassMetadata().getClassName())) {
			return true;
		}
		return typeExcludeFilter.match(metadataReader, metadataReaderFactory);
	}

	/**
	 * Whether the class is one of {@link #MERGED_WIRING} or nested in one of them.
	 *
	 * @param className the binary class name ({@code Outer$Inner} for a nested class)
	 * @return {@code true} for the merged-only wiring
	 */
	public static boolean isMergedWiring(String className) {
		int nested = className.indexOf('$');
		return MERGED_WIRING.contains(nested < 0 ? className : className.substring(0, nested));
	}

	@Override
	public boolean equals(Object obj) {
		return obj != null && getClass() == obj.getClass();
	}

	@Override
	public int hashCode() {
		return getClass().hashCode();
	}
}
