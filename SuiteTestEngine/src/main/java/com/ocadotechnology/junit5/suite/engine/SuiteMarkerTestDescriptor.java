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

import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor;
import org.junit.platform.engine.support.descriptor.ClassSource;

/**
 * An empty container whose {@link ClassSource} is a {@link DynamicTestSuite} class. It is registered as a sibling of
 * the tests selected by that suite, never as their parent.
 * <p>
 * The tests selected by a suite are sourced from the classes returned by the suite method, so without this marker
 * nothing in the test plan refers to the suite class itself. Tools which scan for test classes and then ask the
 * platform whether each of them has tests (for example Surefire 3.6.1 and later) would then conclude that the suite
 * class has no tests and silently skip it.
 * <p>
 * The marker must not become the parent of the selected tests. Surefire reports each test under the top-most container
 * beneath the engine which has a {@link ClassSource}, so nesting the tests would make every failure be reported against
 * the suite class instead of the test class, and changes the shape of the execution tree for every test.
 */
class SuiteMarkerTestDescriptor extends AbstractTestDescriptor {

    private static final String SEGMENT_TYPE = "suite";

    SuiteMarkerTestDescriptor(UniqueId engineId, Class<?> suiteClass) {
        super(engineId.append(SEGMENT_TYPE, suiteClass.getName()), suiteClass.getSimpleName(), ClassSource.from(suiteClass));
    }

    @Override
    public Type getType() {
        return Type.CONTAINER;
    }

    /**
     * The marker has no children, so without this the launcher would prune it from the test plan.
     */
    @Override
    public boolean mayRegisterTests() {
        return true;
    }
}
