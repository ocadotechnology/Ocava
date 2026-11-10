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

import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor;
import org.junit.platform.engine.support.descriptor.ClassSource;

/**
 * Container for the tests selected by a single {@link DynamicTestSuite} class.
 * <p>
 * The tests selected by a suite are sourced from the classes returned by the suite method, so without this container
 * nothing in the test plan refers to the suite class itself. Tools which scan for test classes and then ask the
 * platform whether each of them has tests (for example Surefire 3.6.1 and later) would then conclude that the suite
 * class has no tests and silently skip it. Using the suite class as the {@link ClassSource} of this container makes the
 * suite class visible in the test plan.
 */
class SuiteTestDescriptor extends AbstractTestDescriptor {

    private static final String SEGMENT_TYPE = "suite";

    SuiteTestDescriptor(UniqueId engineId, Class<?> suiteClass) {
        super(engineId.append(SEGMENT_TYPE, suiteClass.getName()), suiteClass.getSimpleName(), ClassSource.from(suiteClass));
    }

    @Override
    public Type getType() {
        return Type.CONTAINER;
    }

    /**
     * Moves the given descriptors, which have been registered directly beneath the engine, to be children of this
     * suite.
     */
    void adopt(TestDescriptor engine, Iterable<? extends TestDescriptor> descriptors) {
        for (TestDescriptor descriptor : descriptors) {
            engine.removeChild(descriptor);
            addChild(descriptor);
        }
    }
}
