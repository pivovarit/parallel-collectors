/*
 * Copyright 2014-2026 Grzegorz Piwowarek, https://4comprehension.com/
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.pivovarit.collectors;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * A {@link FutureTask} that hands over its outcome only once it is settled. A settled task can no longer be
 * cancelled, so whatever runs as a result of the handover is never interrupted by {@code cancel(true)}.
 */
final class SettledOutcomeTask<T> extends FutureTask<T> {

    private final Consumer<? super T> onSuccess;
    private final Consumer<? super Throwable> onFailure;

    SettledOutcomeTask(Callable<T> callable, Consumer<? super T> onSuccess, Consumer<? super Throwable> onFailure) {
        super(callable);
        this.onSuccess = onSuccess;
        this.onFailure = onFailure;
    }

    @Override
    protected void done() {
        switch (state()) {
            case SUCCESS -> onSuccess.accept(resultNow());
            case FAILED -> onFailure.accept(exceptionNow());
            case CANCELLED, RUNNING -> {
                // no outcome to hand over
            }
        }
    }
}
