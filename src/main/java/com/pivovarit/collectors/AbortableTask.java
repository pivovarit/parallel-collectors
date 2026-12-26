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

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A task that needs to be told when whatever wraps it fails, since it might have never been run.
 * It is either run or aborted, whichever comes first, and at most once.
 */
abstract class AbortableTask implements Runnable {

    private final AtomicBoolean claimed = new AtomicBoolean();

    abstract void onRun();

    abstract void onAbort(Throwable e);

    @Override
    public final void run() {
        if (claimed.compareAndSet(false, true)) {
            onRun();
        }
    }

    final void abort(Throwable e) {
        if (claimed.compareAndSet(false, true)) {
            onAbort(e);
        }
    }
}
