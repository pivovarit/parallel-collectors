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

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;

import static java.util.Objects.requireNonNull;

final class ConfigProcessor {

    private static final ExecutorService DEFAULT_EXECUTOR = Executors.newThreadPerTaskExecutor(Thread.ofVirtual()
      .name("parallel-collectors-", 0)
      .factory());

    record Config(boolean ordered, boolean batching, int parallelism, Executor executor, Duration timeout) {
        Config {
            Objects.requireNonNull(executor, "executor can't be null");
        }
    }

    static Config process(List<Option> options) {
        requireNonNull(options, "options can't be null");

        Boolean batching = null;
        Boolean ordered = null;
        Integer parallelism = null;
        Executor executor = null;
        UnaryOperator<Executor> decorator = null;
        UnaryOperator<Runnable> taskDecorator = null;
        Duration timeout = null;

        for (var option : options) {
            switch (option) {
                case Option.Batched ignored -> batching = true;
                case Option.Parallelism(var p) -> parallelism = p;
                case Option.ThreadPool(var e) -> executor = e;
                case Option.Ordered ignored -> ordered = true;
                case Option.ExecutorDecorator(var d) -> decorator = d;
                case Option.TaskDecorator(var d) -> taskDecorator = d;
                case Option.Timeout(var d) -> timeout = d;
            }
        }

        var resolvedExecutor = Objects.requireNonNullElse(executor, DEFAULT_EXECUTOR);
        if (decorator != null) {
            resolvedExecutor = decorator.apply(resolvedExecutor);
            Preconditions.requireValidExecutor(resolvedExecutor);
        }
        if (taskDecorator != null) {
            var td = taskDecorator;
            var delegate = resolvedExecutor;
            resolvedExecutor = r -> delegate.execute(decorate(r, td));
        }

        return new Config(
          Objects.requireNonNullElse(ordered, false),
          Objects.requireNonNullElse(batching, false),
          Objects.requireNonNullElse(parallelism, 0),
          resolvedExecutor,
          timeout);
    }

    private static Runnable decorate(Runnable task, UnaryOperator<Runnable> decorator) {
        var decorated = decorator.apply(task);
        return () -> {
            try {
                decorated.run();
            } catch (Throwable e) {
                if (task instanceof AbortableTask abortable) {
                    abortable.abort(e);
                }
                throw e;
            }
        };
    }

    static String toHumanReadableString(Option option) {
        return switch (option) {
            case Option.Batched ignored -> "batching";
            case Option.Parallelism ignored -> "parallelism";
            case Option.ThreadPool ignored -> "executor";
            case Option.Ordered ignored -> "ordered";
            case Option.ExecutorDecorator ignored -> "executor decorator";
            case Option.TaskDecorator ignored -> "task decorator";
            case Option.Timeout ignored -> "timeout";
        };
    }

    public sealed interface Option {

        enum Ordered implements Option {
            INSTANCE
        }

        enum Batched implements Option {
            INSTANCE
        }

        record ThreadPool(Executor executor) implements Option {
            public ThreadPool {
                Preconditions.requireValidExecutor(executor);
            }
        }

        record Parallelism(int parallelism) implements Option {
            public Parallelism {
                Preconditions.requireValidParallelism(parallelism);
            }
        }

        record ExecutorDecorator(UnaryOperator<Executor> decorator) implements Option {
            public ExecutorDecorator {
                Objects.requireNonNull(decorator, "decorator can't be null");
            }
        }

        record TaskDecorator(UnaryOperator<Runnable> decorator) implements Option {
            public TaskDecorator {
                Objects.requireNonNull(decorator, "decorator can't be null");
            }
        }

        record Timeout(Duration duration) implements Option {
            public Timeout {
                Objects.requireNonNull(duration, "duration can't be null");
                if (duration.isZero() || duration.isNegative()) {
                    throw new IllegalArgumentException("Timeout duration must be greater than 0");
                }
                try {
                    duration.toNanos();
                } catch (ArithmeticException e) {
                    throw new IllegalArgumentException("Timeout duration is too large to convert to nanoseconds", e);
                }
            }
        }
    }
}
