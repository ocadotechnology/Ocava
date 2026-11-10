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
package com.google.common.eventbus;

import com.google.common.util.concurrent.MoreExecutors;

/**
 * A specialized form of EventBus which prevents the bus from swallowing exceptions and sets up the desired Executor and
 * Dispatcher implementations.
 *
 * This implementation has to reside in the google package because it is accessing package-private methods and classes.
 */
public class BlockingEventBus extends EventBus {
    /**
     * Guava's {@code handleSubscriberException} is final and logs (rather than propagates) anything thrown by the
     * exception handler, so the handler records the exception here and {@link #post(Object)} rethrows it. The bus uses
     * a direct executor and an immediate dispatcher, so subscribers always run on the posting thread.
     */
    private static final ThreadLocal<Throwable> SUBSCRIBER_EXCEPTION = new ThreadLocal<>();

    public BlockingEventBus() {
        super("default", MoreExecutors.directExecutor(), Dispatcher.immediate(), (exception, context) -> {
            if (SUBSCRIBER_EXCEPTION.get() == null) {
                SUBSCRIBER_EXCEPTION.set(exception);
            }
        });
    }

    /**
     * The standard implementation of EventBus does not permit propagating Exceptions thrown in Subscribers.  We find it
     * far more useful to propagate these exceptions, allowing us to fail-fast on errors.
     */
    @Override
    public void post(Object event) {
        try {
            super.post(event);
        } catch (Throwable t) {
            SUBSCRIBER_EXCEPTION.remove();
            throw t;
        }
        Throwable thrown = SUBSCRIBER_EXCEPTION.get();
        if (thrown != null) {
            SUBSCRIBER_EXCEPTION.remove();
            throwThrowableUnchecked(thrown);
        }
    }

    /**
     * This will propagate throwables which normally require handling without the compiler requirement to handle them.
     * This makes it possible to propagate checked {@link Exception}s without wrapping them in {@link RuntimeException}s
     */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void throwThrowableUnchecked(Throwable t) throws E {
        throw (E) t;
    }
}
