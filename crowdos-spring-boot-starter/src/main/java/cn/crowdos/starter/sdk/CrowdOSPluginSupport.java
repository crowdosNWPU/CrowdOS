/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * imitations under the License.
 */
package cn.crowdos.starter.sdk;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.algorithms.PaperReference;
import cn.crowdos.kernel.system.SystemResourceCollection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;

/**
 * Developer SDK helper utilities for third-party CrowdOS algorithm plugin authors.
 *
 * <p>Provides convenience methods to:
 * <ul>
 *   <li>Validate {@link PaperReference} annotations on {@link AlgoFactory} and {@link AlgoFactoryProvider} types;</li>
 *   <li>Programmatically register custom {@link AlgoFactory} or {@link AlgoFactoryProvider} implementations
 *       into a Spring-managed {@link CrowdKernel};</li>
 *   <li>Discover SPI-registered {@link AlgoFactoryProvider} plugins on the classpath cleanly.</li>
 * </ul></p>
 */
public final class CrowdOSPluginSupport {

    private static final Logger LOGGER = LoggerFactory.getLogger(CrowdOSPluginSupport.class);
    private static final int MIN_PUBLICATION_YEAR = 1950;
    private static final int MAX_PUBLICATION_YEAR = 2100;

    private CrowdOSPluginSupport() {
    }

    /**
     * Immutable validation outcome for a plugin class or {@link AlgoFactoryProvider}.
     */
    public static final class ValidationResult {

        private final boolean valid;
        private final List<String> errors;
        private final List<String> warnings;
        private final AlgorithmMetadata metadata;

        public ValidationResult(
                boolean valid,
                List<String> errors,
                List<String> warnings,
                AlgorithmMetadata metadata) {
            this.valid = valid;
            this.errors = errors == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(errors));
            this.warnings = warnings == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(warnings));
            this.metadata = metadata;
        }

        public boolean isValid() {
            return valid;
        }

        public List<String> getErrors() {
            return errors;
        }

        public List<String> getWarnings() {
            return warnings;
        }

        public AlgorithmMetadata getMetadata() {
            return metadata;
        }

        public boolean hasPaperReference() {
            return metadata != null && metadata.hasPaperReference();
        }

        @Override
        public String toString() {
            return "ValidationResult{"
                    + "valid=" + valid
                    + ", errors=" + errors
                    + ", warnings=" + warnings
                    + ", metadata=" + metadata
                    + '}';
        }
    }

    /**
     * Immutable descriptor representing a discovered SPI {@link AlgoFactoryProvider} plugin.
     */
    public static final class DiscoveredPlugin {

        private final String name;
        private final String providerClassName;
        private final AlgorithmMetadata metadata;

        public DiscoveredPlugin(String name, String providerClassName, AlgorithmMetadata metadata) {
            if (name == null || name.trim().isEmpty()) {
                throw new IllegalArgumentException("Plugin name must not be null or blank");
            }
            if (providerClassName == null || providerClassName.trim().isEmpty()) {
                throw new IllegalArgumentException("Provider class name must not be null or blank");
            }
            this.name = name.trim();
            this.providerClassName = providerClassName.trim();
            this.metadata = metadata != null
                    ? metadata
                    : AlgorithmMetadata.withoutPaperReference(this.name);
        }

        public String getName() {
            return name;
        }

        public String getProviderClassName() {
            return providerClassName;
        }

        public AlgorithmMetadata getMetadata() {
            return metadata;
        }

        public boolean hasPaperReference() {
            return metadata.hasPaperReference();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof DiscoveredPlugin)) return false;
            DiscoveredPlugin that = (DiscoveredPlugin) o;
            return Objects.equals(name, that.name)
                    && Objects.equals(providerClassName, that.providerClassName)
                    && Objects.equals(metadata, that.metadata);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, providerClassName, metadata);
        }

        @Override
        public String toString() {
            return "DiscoveredPlugin{"
                    + "name='" + name + '\''
                    + ", providerClassName='" + providerClassName + '\''
                    + ", hasPaperReference=" + hasPaperReference()
                    + '}';
        }
    }

    /**
     * Checks whether the supplied class (or any of its superclasses/interfaces) declares {@link PaperReference}.
     *
     * @param pluginClass candidate {@link AlgoFactory} or {@link AlgoFactoryProvider} class
     * @return {@code true} if {@link PaperReference} is present
     */
    public static boolean hasPaperReference(Class<?> pluginClass) {
        return pluginClass != null && AlgorithmMetadata.findPaperReference(pluginClass) != null;
    }

    /**
     * Requires a valid {@link PaperReference} annotation on {@code pluginClass}, throwing
     * {@link IllegalArgumentException} if missing or containing invalid required fields.
     *
     * @param pluginClass candidate {@link AlgoFactory} or {@link AlgoFactoryProvider} class
     * @return validated {@link PaperReference} annotation
     * @throws IllegalArgumentException if missing or invalid
     */
    public static PaperReference requirePaperReference(Class<?> pluginClass) {
        ValidationResult result = validatePaperReference(pluginClass);
        if (!result.isValid()) {
            throw new IllegalArgumentException(
                    "Invalid @PaperReference on "
                            + (pluginClass == null ? "null" : pluginClass.getName())
                            + ": " + String.join("; ", result.getErrors())
            );
        }
        return AlgorithmMetadata.findPaperReference(pluginClass);
    }

    /**
     * Validates {@link PaperReference} presence and field completeness on the given class.
     *
     * @param pluginClass candidate class (typically an {@link AlgoFactory} or {@link AlgoFactoryProvider})
     * @return detailed {@link ValidationResult}
     */
    public static ValidationResult validatePaperReference(Class<?> pluginClass) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (pluginClass == null) {
            errors.add("Plugin class must not be null");
            return new ValidationResult(false, errors, warnings, null);
        }

        PaperReference ref = AlgorithmMetadata.findPaperReference(pluginClass);
        if (ref == null) {
            errors.add("Missing @PaperReference annotation on " + pluginClass.getName());
            return new ValidationResult(false, errors, warnings, null);
        }

        validateReferenceFields(ref, errors, warnings);
        AlgorithmMetadata metadata = AlgorithmMetadata.fromPaperReference(pluginClass.getSimpleName(), ref);
        return new ValidationResult(errors.isEmpty(), errors, warnings, metadata);
    }

    /**
     * Convenience overload validating {@link PaperReference} on an {@link AlgoFactory} instance.
     *
     * @param factory algorithm factory instance
     * @return detailed {@link ValidationResult}
     */
    public static ValidationResult validatePaperReference(AlgoFactory factory) {
        if (factory == null) {
            return new ValidationResult(
                    false,
                    Collections.singletonList("AlgoFactory must not be null"),
                    Collections.<String>emptyList(),
                    null
            );
        }
        return validatePaperReference(factory.getClass());
    }

    /**
     * Convenience overload validating {@link PaperReference} on an {@link AlgoFactoryProvider} instance.
     *
     * @param provider algorithm factory provider instance
     * @return detailed {@link ValidationResult}
     */
    public static ValidationResult validatePaperReference(AlgoFactoryProvider provider) {
        if (provider == null) {
            return new ValidationResult(
                    false,
                    Collections.singletonList("AlgoFactoryProvider must not be null"),
                    Collections.<String>emptyList(),
                    null
            );
        }
        return validatePaperReference(provider.getClass());
    }

    /**
     * Performs holistic validation of an {@link AlgoFactoryProvider} plugin, checking its algorithm name,
     * factory creation, and {@link PaperReference} metadata across both factory and provider classes.
     *
     * @param provider              SPI provider to validate
     * @param resources             optional {@link SystemResourceCollection} (a fresh empty instance is used if null)
     * @param requirePaperReference whether absence of {@link PaperReference} should fail validation
     * @return detailed {@link ValidationResult}
     */
    public static ValidationResult validatePlugin(
            AlgoFactoryProvider provider,
            SystemResourceCollection resources,
            boolean requirePaperReference) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (provider == null) {
            errors.add("AlgoFactoryProvider must not be null");
            return new ValidationResult(false, errors, warnings, null);
        }

        String rawName = provider.getName();
        String trimmedName = (rawName == null) ? "" : rawName.trim();
        if (trimmedName.isEmpty()) {
            errors.add("AlgoFactoryProvider.getName() must not be null or blank");
        }

        SystemResourceCollection effectiveResources =
                (resources != null) ? resources : new SystemResourceCollection();
        AlgoFactory factory = null;
        try {
            factory = provider.create(effectiveResources);
            if (factory == null) {
                errors.add("AlgoFactoryProvider.create(...) returned null");
            }
        } catch (RuntimeException ex) {
            errors.add("AlgoFactoryProvider.create(...) threw " + ex.getClass().getSimpleName()
                    + ": " + ex.getMessage());
        }

        PaperReference ref = null;
        if (factory != null) {
            ref = AlgorithmMetadata.findPaperReference(factory.getClass());
        }
        if (ref == null) {
            ref = AlgorithmMetadata.findPaperReference(provider.getClass());
        }

        AlgorithmMetadata metadata = null;
        if (ref != null) {
            validateReferenceFields(ref, errors, warnings);
            if (!trimmedName.isEmpty()) {
                metadata = AlgorithmMetadata.fromPaperReference(trimmedName, ref);
            }
        } else {
            String message = "No @PaperReference annotation found on factory or provider for '"
                    + (trimmedName.isEmpty() ? provider.getClass().getName() : trimmedName) + "'";
            if (requirePaperReference) {
                errors.add(message);
            } else {
                warnings.add(message);
            }
            if (!trimmedName.isEmpty()) {
                metadata = AlgorithmMetadata.withoutPaperReference(trimmedName);
            }
        }

        return new ValidationResult(errors.isEmpty(), errors, warnings, metadata);
    }

    /**
     * Programmatically registers a custom {@link AlgoFactory} into a Spring-managed {@link CrowdKernel}.
     *
     * @param kernel  initialized CrowdKernel instance
     * @param name    non-blank algorithm identifier
     * @param factory algorithm factory instance
     * @return resolved {@link AlgorithmMetadata} stored in the kernel
     */
    public static AlgorithmMetadata registerAlgorithm(CrowdKernel kernel, String name, AlgoFactory factory) {
        return registerAlgorithm(kernel, name, factory, false, false);
    }

    /**
     * Programmatically registers a custom {@link AlgoFactory} into a Spring-managed {@link CrowdKernel},
     * optionally activating it immediately.
     *
     * @param kernel            initialized CrowdKernel instance
     * @param name              non-blank algorithm identifier
     * @param factory           algorithm factory instance
     * @param selectImmediately when {@code true}, calls {@link CrowdKernel#algoSelect(String)} after registration
     * @return resolved {@link AlgorithmMetadata} stored in the kernel
     */
    public static AlgorithmMetadata registerAlgorithm(
            CrowdKernel kernel,
            String name,
            AlgoFactory factory,
            boolean selectImmediately) {
        return registerAlgorithm(kernel, name, factory, selectImmediately, false);
    }

    /**
     * Programmatically registers a custom {@link AlgoFactory} into a Spring-managed {@link CrowdKernel},
     * optionally enforcing {@link PaperReference} presence and activating it immediately.
     *
     * @param kernel                initialized CrowdKernel instance
     * @param name                  non-blank algorithm identifier
     * @param factory               algorithm factory instance
     * @param selectImmediately     when {@code true}, activates the algorithm immediately
     * @param requirePaperReference when {@code true}, requires a valid {@link PaperReference} on {@code factory}
     * @return resolved {@link AlgorithmMetadata} stored in the kernel
     */
    public static AlgorithmMetadata registerAlgorithm(
            CrowdKernel kernel,
            String name,
            AlgoFactory factory,
            boolean selectImmediately,
            boolean requirePaperReference) {
        validateInitializedKernel(kernel);
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        if (factory == null) {
            throw new IllegalArgumentException("AlgoFactory must not be null");
        }
        if (requirePaperReference) {
            requirePaperReference(factory.getClass());
        }

        String trimmedName = name.trim();
        kernel.registerAlgoFactory(trimmedName, factory);
        if (selectImmediately) {
            kernel.algoSelect(trimmedName);
        }
        return kernel.getAlgorithmMetadata(trimmedName);
    }

    /**
     * Instantiates and registers an {@link AlgoFactoryProvider} programmatically into an initialized
     * Spring-managed {@link CrowdKernel}.
     *
     * <p>Annotating the {@link AlgoFactory} class with {@link PaperReference} is recommended so
     * {@link CrowdKernel#getAlgorithmMetadata(String)} reflects paper metadata directly.</p>
     *
     * @param kernel                initialized CrowdKernel instance
     * @param provider              algorithm provider to register
     * @param selectImmediately     when {@code true}, activates the algorithm immediately
     * @param requirePaperReference when {@code true}, requires a valid {@link PaperReference} on factory or provider
     * @return resolved {@link AlgorithmMetadata}
     */
    public static AlgorithmMetadata registerProvider(
            CrowdKernel kernel,
            AlgoFactoryProvider provider,
            boolean selectImmediately,
            boolean requirePaperReference) {
        validateInitializedKernel(kernel);
        if (provider == null) {
            throw new IllegalArgumentException("AlgoFactoryProvider must not be null");
        }
        String rawName = provider.getName();
        if (rawName == null || rawName.trim().isEmpty()) {
            throw new IllegalArgumentException("AlgoFactoryProvider.getName() must not be null or blank");
        }
        String trimmedName = rawName.trim();
        AlgoFactory factory = provider.create(kernel.getSystemResourceCollection());
        if (factory == null) {
            throw new IllegalArgumentException(
                    "AlgoFactoryProvider '" + trimmedName + "' created a null AlgoFactory"
            );
        }

        if (requirePaperReference) {
            PaperReference ref = AlgorithmMetadata.findPaperReference(factory.getClass());
            Class<?> targetClass = (ref != null) ? factory.getClass() : provider.getClass();
            requirePaperReference(targetClass);
        }

        kernel.registerAlgoFactory(trimmedName, factory);
        if (selectImmediately) {
            kernel.algoSelect(trimmedName);
        }

        AlgorithmMetadata kernelMetadata = kernel.getAlgorithmMetadata(trimmedName);
        if (kernelMetadata != null && kernelMetadata.hasPaperReference()) {
            return kernelMetadata;
        }
        return AlgorithmMetadata.resolve(trimmedName, factory.getClass(), provider.getClass());
    }

    /**
     * Discovers all {@link AlgoFactoryProvider} SPI plugins visible to the current thread context
     * {@link ClassLoader} (falling back to {@link CrowdOSPluginSupport}'s class loader).
     *
     * @return unmodifiable list of discovered SPI plugins
     */
    public static List<DiscoveredPlugin> discoverSpiPlugins() {
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        return discoverSpiPlugins(contextLoader != null ? contextLoader : CrowdOSPluginSupport.class.getClassLoader());
    }

    /**
     * Discovers all {@link AlgoFactoryProvider} SPI plugins visible to the given {@link ClassLoader}.
     *
     * @param classLoader class loader used by {@link ServiceLoader}
     * @return unmodifiable list of discovered SPI plugins
     */
    public static List<DiscoveredPlugin> discoverSpiPlugins(ClassLoader classLoader) {
        ClassLoader effectiveLoader = (classLoader != null)
                ? classLoader
                : CrowdOSPluginSupport.class.getClassLoader();
        ServiceLoader<AlgoFactoryProvider> loader = ServiceLoader.load(AlgoFactoryProvider.class, effectiveLoader);
        SystemResourceCollection probeResources = new SystemResourceCollection();
        List<DiscoveredPlugin> plugins = new ArrayList<>();

        for (AlgoFactoryProvider provider : loader) {
            if (provider == null) {
                continue;
            }
            String name = provider.getName();
            if (name == null || name.trim().isEmpty()) {
                LOGGER.warn("Skipping SPI AlgoFactoryProvider {} with blank name", provider.getClass().getName());
                continue;
            }
            String trimmedName = name.trim();
            AlgorithmMetadata metadata = resolveProviderMetadata(trimmedName, provider, probeResources);
            plugins.add(new DiscoveredPlugin(trimmedName, provider.getClass().getName(), metadata));
        }

        return Collections.unmodifiableList(plugins);
    }

    /**
     * Discovers all {@link AlgoFactoryProvider} SPI plugins and enriches them with metadata
     * already registered in the given initialized {@link CrowdKernel}.
     *
     * @param kernel initialized CrowdKernel instance
     * @return unmodifiable list of discovered SPI plugins
     */
    public static List<DiscoveredPlugin> discoverSpiPlugins(CrowdKernel kernel) {
        validateInitializedKernel(kernel);
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        ClassLoader effectiveLoader = (contextLoader != null)
                ? contextLoader
                : CrowdOSPluginSupport.class.getClassLoader();
        ServiceLoader<AlgoFactoryProvider> loader = ServiceLoader.load(AlgoFactoryProvider.class, effectiveLoader);
        List<DiscoveredPlugin> plugins = new ArrayList<>();

        for (AlgoFactoryProvider provider : loader) {
            if (provider == null) {
                continue;
            }
            String name = provider.getName();
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            String trimmedName = name.trim();
            AlgorithmMetadata metadata = kernel.getAlgorithmMetadata(trimmedName);
            if (metadata == null) {
                metadata = resolveProviderMetadata(trimmedName, provider, kernel.getSystemResourceCollection());
            }
            plugins.add(new DiscoveredPlugin(trimmedName, provider.getClass().getName(), metadata));
        }

        return Collections.unmodifiableList(plugins);
    }

    /**
     * Convenience helper returning the names of all SPI-discovered {@link AlgoFactoryProvider} plugins.
     *
     * @return unmodifiable list of SPI plugin names
     */
    public static List<String> listDiscoveredSpiNames() {
        List<DiscoveredPlugin> plugins = discoverSpiPlugins();
        List<String> names = new ArrayList<>(plugins.size());
        for (DiscoveredPlugin plugin : plugins) {
            names.add(plugin.getName());
        }
        return Collections.unmodifiableList(names);
    }

    private static AlgorithmMetadata resolveProviderMetadata(
            String name,
            AlgoFactoryProvider provider,
            SystemResourceCollection resources) {
        PaperReference onProvider = AlgorithmMetadata.findPaperReference(provider.getClass());
        if (onProvider != null) {
            return AlgorithmMetadata.fromPaperReference(name, onProvider);
        }
        try {
            AlgoFactory factory = provider.create(resources);
            if (factory != null) {
                return AlgorithmMetadata.resolve(name, factory.getClass(), provider.getClass());
            }
        } catch (RuntimeException ex) {
            LOGGER.debug(
                    "Unable to instantiate factory from SPI provider {} during metadata inspection: {}",
                    provider.getClass().getName(),
                    ex.getMessage()
            );
        }
        return AlgorithmMetadata.withoutPaperReference(name);
    }

    private static void validateInitializedKernel(CrowdKernel kernel) {
        if (kernel == null) {
            throw new IllegalArgumentException("CrowdKernel must not be null");
        }
        if (!kernel.isInitialed()) {
            throw new IllegalStateException("CrowdKernel must be initialized before invoking plugin operations");
        }
    }

    private static void validateReferenceFields(
            PaperReference ref,
            List<String> errors,
            List<String> warnings) {
        if (isBlank(ref.title())) {
            errors.add("@PaperReference.title must not be blank");
        }
        if (isBlank(ref.authors())) {
            errors.add("@PaperReference.authors must not be blank");
        }
        if (isBlank(ref.venue())) {
            errors.add("@PaperReference.venue must not be blank");
        }
        if (ref.year() < MIN_PUBLICATION_YEAR || ref.year() > MAX_PUBLICATION_YEAR) {
            errors.add("@PaperReference.year must be between "
                    + MIN_PUBLICATION_YEAR + " and " + MAX_PUBLICATION_YEAR + ", got " + ref.year());
        }
        if (isBlank(ref.category())) {
            warnings.add("@PaperReference.category is blank; consider specifying a problem category");
        }
        if (isBlank(ref.summary())) {
            warnings.add("@PaperReference.summary is blank; consider adding a concise strategy summary");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
