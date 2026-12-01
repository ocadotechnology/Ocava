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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.EngineFilter;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherFactory;

/**
 * Surefire 3.6.1 and later scan the test classes directory for candidate classes and then discover them in a single
 * launcher request. A candidate is only run if some {@link TestIdentifier} in the resulting {@link TestPlan} has the
 * candidate as its class (via a {@link ClassSource} or {@link MethodSource}). Candidates for which this is not the case
 * are silently dropped, which resulted in "No tests were executed" for every {@link DynamicTestSuite}, because
 * the tests of a suite are sourced from the classes returned by the suite method and not from the suite class.
 * <p>
 * These tests apply the same check as Surefire to the real launcher, so that the behaviour can be verified without
 * having to run Surefire.
 */
class SuiteClassVisibleInTestPlanTest {
    @Test
    void suiteClassIsAcceptedByTheSurefireScannerCheck() {
        Set<String> classesWithTests = classNamesWithTests(SurefireScannedSuite.class);

        assertTrue(classesWithTests.contains(
                SurefireScannedSuite.class.getName()),
                "The suite class must be present in the test plan, otherwise Surefire drops it. Classes found: " + classesWithTests);
    }

    @Test
    void suiteIsAcceptedByTheSurefireScannerCheckWhenOnlyTheSuiteEngineIsEnabled() {
        Set<String> classesWithTests = classNamesWithTests(true, SurefireScannedSuite.class);

        assertTrue(
                classesWithTests.contains(SurefireScannedSuite.class.getName()),
                "Classes found: " + classesWithTests);
    }

    /**
     * Surefire reports a test under the top-most container beneath the engine which has a class source
     * ({@code RunListenerAdapter.findTopParent}). Failures must be reported against the class containing the test, not
     * against the suite, so the suite must not be an ancestor of any test.
     */
    @Test
    void testsAreReportedAgainstTheirOwnClassAndNotTheSuite() {
        TestPlan testPlan = discover(SurefireScannedSuite.class);

        Set<String> topClassesOfTests = new HashSet<>();
        testPlan.getRoots().stream()
                .flatMap(root -> testPlan.getDescendants(root).stream())
                .filter(TestIdentifier::isTest)
                .forEach(test -> topClassesOfTests.add(sourceClassName(topParentBeneathEngine(testPlan, test))));

        assertEquals(Set.of(SurefireScannedFirstClass.class.getName(), SurefireScannedSecondClass.class.getName()), topClassesOfTests);
    }

    @Test
    void suiteClassIsAnEmptyContainerBesideTheTests() {
        TestPlan testPlan = discover(SurefireScannedSuite.class);

        TestIdentifier suite = testPlan.getRoots().stream()
                .flatMap(root -> testPlan.getChildren(root).stream())
                .filter(identifier -> sourceClassName(identifier).equals(SurefireScannedSuite.class.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No identifier sourced from the suite class beneath the engine"));

        assertTrue(suite.isContainer());
        assertTrue(testPlan.getChildren(suite).isEmpty(), "The suite marker must not contain the tests");
    }

    @Test
    void selectedClassesAreStillInTheTestPlan() {
        TestPlan testPlan = discover(SurefireScannedSuite.class);

        long tests = testPlan.getRoots().stream()
                .flatMap(root -> testPlan.getDescendants(root).stream())
                .filter(TestIdentifier::isTest)
                .count();
        assertEquals(2, tests, "Both test methods should still be discovered");
    }

    @Test
    void suiteWithNoTestsDoesNotAppearInTheTestPlan() {
        Set<String> classesWithTests = classNamesWithTests(EmptySurefireScannedSuite.class);

        assertTrue(classesWithTests.isEmpty(), "A suite which selects no tests should not be reported as having tests: " + classesWithTests);
    }

    /**
     * Suites which each select the same test class (e.g. one suite per random seed, all selecting the same scenario)
     * share a single descriptor for that class. Every one of the suites must still be visible in the test plan,
     * not just the first one discovered.
     */
    @Test
    void everySuiteSelectingTheSameClassIsAcceptedByTheSurefireScannerCheck() {
        Set<String> classesWithTests = classNamesWithTests(FirstSharedClassSuite.class, SecondSharedClassSuite.class, ThirdSharedClassSuite.class);

        assertEquals(
                Set.of(FirstSharedClassSuite.class.getName(), SecondSharedClassSuite.class.getName(), ThirdSharedClassSuite.class.getName()),
                classesWithTests);
    }

    private static Set<String> classNamesWithTests(Class<?>... candidates) {
        return classNamesWithTests(false, candidates);
    }

    /**
     * Mirrors {@code org.apache.maven.surefire.junitplatform.TestPlanScannerFilter}: discover all the candidates in one
     * request and keep the candidates which are the class of at least one identifier in the plan.
     */
    private static Set<String> classNamesWithTests(boolean onlySuiteEngine, Class<?>... candidates) {
        Set<String> candidateNames = new HashSet<>();
        for (Class<?> candidate : candidates) {
            candidateNames.add(candidate.getName());
        }

        TestPlan testPlan = discover(onlySuiteEngine ? new SuiteEngine().getId() : null, candidates);
        Set<String> found = new HashSet<>();
        for (TestIdentifier root : testPlan.getRoots()) {
            collect(testPlan, root, candidateNames, found);
        }
        return found;
    }

    private static void collect(TestPlan testPlan, TestIdentifier identifier, Set<String> candidates, Set<String> collected) {
        String className = sourceClassName(identifier);
        if (candidates.contains(className)) {
            collected.add(className);
        }
        for (TestIdentifier child : testPlan.getChildren(identifier)) {
            collect(testPlan, child, candidates, collected);
        }
    }

    private static TestIdentifier topParentBeneathEngine(TestPlan testPlan, TestIdentifier identifier) {
        TestIdentifier current = identifier;
        while (true) {
            TestIdentifier parent = testPlan.getParent(current).orElseThrow();
            if (testPlan.getParent(parent).isEmpty()) {
                return current;
            }
            current = parent;
        }
    }

    private static String sourceClassName(TestIdentifier identifier) {
        return identifier.getSource().map(SuiteClassVisibleInTestPlanTest::sourceClassName).orElse("");
    }

    private static String sourceClassName(TestSource source) {
        if (source instanceof ClassSource classSource) {
            return classSource.getClassName();
        }
        if (source instanceof MethodSource methodSource) {
            return methodSource.getClassName();
        }
        return "";
    }

    private static TestPlan discover(Class<?>... candidates) {
        return discover(null, candidates);
    }

    private static TestPlan discover(String onlyEngineId, Class<?>... candidates) {
        var builder = request().selectors(Arrays.stream(candidates).map(c -> selectClass(c)).toList());
        if (onlyEngineId != null) {
            builder.filters(EngineFilter.includeEngines(onlyEngineId));
        }
        LauncherDiscoveryRequest discoveryRequest = builder.build();
        Launcher launcher = LauncherFactory.create();
        return launcher.discover(discoveryRequest);
    }

    @DynamicTestSuite
    @SelectFromMethod(name = "suite")
    static class SurefireScannedSuite {
        static List<Class> suite() {
            return Arrays.asList(SurefireScannedFirstClass.class, SurefireScannedSecondClass.class);
        }
    }

    @DynamicTestSuite
    @SelectFromMethod(name = "suite")
    static class EmptySurefireScannedSuite {
        static List<Class> suite() {
            return List.of();
        }
    }

    @DynamicTestSuite
    @SelectFromMethod(name = "suite")
    static class FirstSharedClassSuite {
        static List<Class> suite() {
            return List.of(SurefireScannedFirstClass.class);
        }
    }

    @DynamicTestSuite
    @SelectFromMethod(name = "suite")
    static class SecondSharedClassSuite {
        static List<Class> suite() {
            return List.of(SurefireScannedFirstClass.class);
        }
    }

    @DynamicTestSuite
    @SelectFromMethod(name = "suite")
    static class ThirdSharedClassSuite {
        static List<Class> suite() {
            return List.of(SurefireScannedFirstClass.class);
        }
    }

    static class SurefireScannedFirstClass {
        @Test
        void aTest() {
            assertTrue(true);
        }
    }

    static class SurefireScannedSecondClass {
        @Test
        void bTest() {
            assertTrue(true);
        }
    }
}
