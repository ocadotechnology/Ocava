/*
 * Copyright © 2017-2026 Ocado (Ocava)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.ocadotechnology.junit5.suite.engine;

import static org.junit.platform.commons.util.ReflectionUtils.isStatic;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.engine.config.DefaultJupiterConfiguration;
import org.junit.jupiter.engine.descriptor.JupiterEngineDescriptor;
import org.junit.jupiter.engine.discovery.DiscoverySelectorResolver;
import org.junit.jupiter.engine.discovery.TestTemplateWrappingDiscoverySelectorResolver;
import org.junit.jupiter.engine.execution.JupiterEngineExecutionContext;
import org.junit.jupiter.engine.execution.LauncherStoreFacade;
import org.junit.platform.commons.support.scanning.ClassFilter;
import org.junit.platform.engine.DiscoveryFilter;
import org.junit.platform.engine.EngineDiscoveryRequest;
import org.junit.platform.engine.ExecutionRequest;
import org.junit.platform.engine.Filter;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.discovery.ClassNameFilter;
import org.junit.platform.engine.discovery.ClassSelector;
import org.junit.platform.engine.discovery.PackageNameFilter;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.discovery.DiscoveryIssueReporter;
import org.junit.platform.engine.support.hierarchical.HierarchicalTestEngine;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

public class SuiteEngine extends HierarchicalTestEngine<JupiterEngineExecutionContext> {

    private static final String ENGINE_ID = "suite-engine";
    private static final String TEMPLATE_ALL_TESTS = "com.ocadotechnology.junit5.suite.engine.templateAllTests";
    private static final String EXIT_ON_EXCEPTION = "com.ocadotechnology.junit5.suite.engine.systemExitOnException";

    @Override
    public String getId() {
        return ENGINE_ID;
    }

    @SuppressFBWarnings(value = "DM_EXIT", justification = "We do expect to exit here")
    @Override
    public TestDescriptor discover(EngineDiscoveryRequest discoveryRequest, UniqueId uniqueId) {
        DiscoveryIssueReporter issueReporter = DiscoveryIssueReporter.forwarding(discoveryRequest.getDiscoveryListener(), uniqueId);
        JupiterEngineDescriptor engine = new JupiterEngineDescriptor(
                uniqueId,
                new DefaultJupiterConfiguration(discoveryRequest.getConfigurationParameters(), discoveryRequest.getOutputDirectoryCreator(), issueReporter));

        List<DiscoveryFilter<String>> filters = new ArrayList<>();
        filters.addAll(discoveryRequest.getFiltersByType(ClassNameFilter.class));
        filters.addAll(discoveryRequest.getFiltersByType(PackageNameFilter.class));
        ClassFilter classFilter = ClassFilter.of(Filter.composeFilters(filters).toPredicate(), c -> true);

        // just class selection is needed for this engine
        List<? extends Class<?>> candidates = discoveryRequest
                .getSelectorsByType(ClassSelector.class)
                .stream()
                .map(ClassSelector::getJavaClass)
                .filter(c -> classFilter.match(c.getName()))
                .filter(c -> c.isAnnotationPresent(DynamicTestSuite.class))
                .toList();

        boolean exitOnException = getExitOnExceptionFlag(engine);

        for (Class<?> candidate : candidates) {
            try {
                handleCandidate(engine, candidate);
            } catch (Exception e) {
                e.printStackTrace();

                if (exitOnException) {
                    System.err.println("Exception caught while getting test descriptor. Exiting system in order to fail tests");
                    System.exit(3);
                }
            }
        }

        return engine;
    }

    private Boolean getExitOnExceptionFlag(JupiterEngineDescriptor engine) {
        return engine.getConfiguration().getRawConfigurationParameter(EXIT_ON_EXCEPTION)
                .map(Boolean::parseBoolean)
                .orElse(false);
    }

    @Override
    protected JupiterEngineExecutionContext createExecutionContext(ExecutionRequest request) {
        // I'm fairly sure we shouldn't get here and the "forwarding" reporter isn't obvious to construct in an execution context
        DiscoveryIssueReporter issueReporter = DiscoveryIssueReporter.consuming(issue -> {
            throw new IllegalStateException(issue.message());
        });
        return new JupiterEngineExecutionContext(
                request.getEngineExecutionListener(),
                new DefaultJupiterConfiguration(request.getConfigurationParameters(), request.getOutputDirectoryCreator(), issueReporter),
                new LauncherStoreFacade(request.getStore()));
    }

    private void handleCandidate(JupiterEngineDescriptor engine, Class<?> candidate) throws InvocationTargetException, IllegalAccessException {
        SelectFromMethod methodDefinition = candidate.getAnnotation(SelectFromMethod.class);
        if (methodDefinition == null) {
            throw new IllegalStateException("No @SelectFromMethod annotation provided for test class " + candidate.getSimpleName());
        }

        Method suite;
        try {
            //in the future, we make this configurable or look for an annotation that points to a method with name
            suite = candidate.getDeclaredMethod(methodDefinition.name());
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("No method matching declared name " + methodDefinition.name() + " found on test class " + candidate.getSimpleName());
        }

        if (!isStatic(suite)) {
            throw new IllegalStateException("Suite method " + methodDefinition.name() + " on test class " + candidate.getSimpleName() + " is not static.");
        }

        List<Class> selectedClasses = convertToClasses(suite).toList();

        boolean useTestTemplateWrappingDiscoverySelectorForAllTests = engine.getConfiguration().getRawConfigurationParameter(TEMPLATE_ALL_TESTS)
                .map(Boolean::parseBoolean)
                .orElse(false);

        selectedClasses
                .forEach(clazz -> {
                    EngineDiscoveryRequest discoveryRequest = request().selectors(selectClass(clazz)).build();
                    DiscoveryIssueReporter issueReporter = DiscoveryIssueReporter.forwarding(discoveryRequest.getDiscoveryListener(), engine.getUniqueId());
                    getDiscoverySelectorResolver(clazz, useTestTemplateWrappingDiscoverySelectorForAllTests)
                            .resolveSelectors(discoveryRequest, engine, issueReporter);
                });

        // Register the suite class in the test plan, so that tools such as Surefire which only run a scanned class if the
        // test plan refers to it do not drop the suite. This is deliberately a sibling of the discovered tests rather than
        // their parent: see SuiteMarkerTestDescriptor.
        // Several suites may select the same test class (e.g. one suite per random seed). The descriptor of that class is
        // then shared, so a later suite adds no new descriptors. We therefore cannot tell whether a suite has tests by looking
        // for newly added descriptors; instead we check that a descriptor exists for any of the classes it selected.
        if (hasDescriptorForAnyOf(engine, selectedClasses)) {
            engine.addChild(new SuiteMarkerTestDescriptor(engine.getUniqueId(), candidate));
        }
    }

    private static boolean hasDescriptorForAnyOf(JupiterEngineDescriptor engine, Collection<Class> classes) {
        return engine.getChildren().stream()
                .map(TestDescriptor::getSource)
                .flatMap(Optional::stream)
                .filter(ClassSource.class::isInstance)
                .map(source -> ((ClassSource) source).getClassName())
                .anyMatch(className -> classes.stream().anyMatch(clazz -> clazz.getName().equals(className)));
    }

    /**
     * Returns discoverySelectorResolver for a given test class.
     * If the templateAllTests config parameter is set to true it always returns TestTemplateWrappingDiscoverySelectorResolver.
     * If the test is annotated with @ExtendsWith(...) and one of the extended classes implements TestSuiteTemplateExtension
     * it returns TestTemplateWrappingDiscoverySelectorResolver.
     * Otherwise it returns the default DiscoverySelectorResolver.
     */
    private DiscoverySelectorResolverMethod getDiscoverySelectorResolver(Class clazz, boolean useTestTemplateWrappingDiscoverySelectorForAllTests) {
        if (useTestTemplateWrappingDiscoverySelectorForAllTests) {
            return TestTemplateWrappingDiscoverySelectorResolver::resolveSelectors;
        }

        // check if the class is annotated with @ExtendsWIth(...)
        ExtendWith extendWith = (ExtendWith) clazz.getAnnotation(ExtendWith.class);
        if (extendWith == null) {
            return DiscoverySelectorResolver::resolveSelectors;
        }

        Class<? extends Extension>[] extensionClasses = extendWith.value();
        // check if any of the extended classes implement TestSuiteTemplateExtension
        boolean classHasTestSuiteTemplateExtension = Arrays.stream(extensionClasses)
                .anyMatch(extensionClass ->
                        Arrays.stream(extensionClass.getInterfaces())
                                .anyMatch(i -> i.isAssignableFrom(TestSuiteTemplateExtension.class)));

        return classHasTestSuiteTemplateExtension
                ? TestTemplateWrappingDiscoverySelectorResolver::resolveSelectors
                : DiscoverySelectorResolver::resolveSelectors;
    }

    @FunctionalInterface
    private interface DiscoverySelectorResolverMethod {
        void resolveSelectors(EngineDiscoveryRequest request, JupiterEngineDescriptor engineDescriptor, DiscoveryIssueReporter issueReporter);
    }

    private Stream<Class> convertToClasses(Method suite) throws InvocationTargetException, IllegalAccessException {
        Object value = suite.invoke(null);
        Stream<?> stream;
        if (value instanceof Stream) {
            stream = (Stream) value;
        } else if (value instanceof Collection) {
            stream = ((Collection) value).stream();
        } else if (value instanceof Object[]) {
            stream = Stream.of((Object[]) value);
        } else {
            throw new IllegalStateException("Suite method return type is not a Collection, Stream or Array");
        }
        return stream
                .map(e -> {
                    if (e instanceof Class) {
                        return (Class) e;
                    }
                    throw new IllegalStateException("Suite method return value elements are not of type class" + e);
                });
    }
}
