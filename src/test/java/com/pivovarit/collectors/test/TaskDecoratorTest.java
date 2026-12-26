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
package com.pivovarit.collectors.test;

import com.pivovarit.collectors.ParallelCollectors;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class TaskDecoratorTest {

    private static final Executor SILENT = task -> Thread.ofVirtual()
      .uncaughtExceptionHandler((t, e) -> {})
      .start(task);

    @Test
    void shouldInterceptTasksViaDecoratorOnCollecting() {
        var intercepted = new AtomicInteger();

        var result = Stream.of(1, 2, 3)
          .collect(ParallelCollectors.parallel(i -> i, c -> c
            .taskDecorator(task -> () -> {
                intercepted.incrementAndGet();
                task.run();
            }), toList()))
          .join();

        assertThat(result).containsExactlyInAnyOrder(1, 2, 3);
        assertThat(intercepted.get()).isEqualTo(3);
    }

    @Test
    void shouldInterceptTasksViaDecoratorOnStreaming() {
        var intercepted = new AtomicInteger();

        var result = Stream.of(1, 2, 3)
          .collect(ParallelCollectors.parallelToStream(i -> i, c -> c
            .taskDecorator(task -> () -> {
                intercepted.incrementAndGet();
                task.run();
            })))
          .toList();

        assertThat(result).containsExactlyInAnyOrder(1, 2, 3);
        assertThat(intercepted.get()).isEqualTo(3);
    }

    @Test
    void shouldApplyDecoratorWithParallelism() {
        var intercepted = new AtomicInteger();

        var result = Stream.of(1, 2, 3, 4, 5)
          .collect(ParallelCollectors.parallelToStream(i -> i, c -> c
            .parallelism(2)
            .taskDecorator(task -> () -> {
                intercepted.incrementAndGet();
                task.run();
            })))
          .toList();

        assertThat(result).containsExactlyInAnyOrder(1, 2, 3, 4, 5);
        assertThat(intercepted.get()).isEqualTo(5);
    }

    @Test
    void shouldApplyDecoratorOnOrderedStreaming() {
        var intercepted = new AtomicInteger();
        var source = List.of(1, 2, 3, 4, 5);

        var result = source.stream()
          .collect(ParallelCollectors.parallelToStream(i -> i, c -> c
            .ordered()
            .taskDecorator(task -> () -> {
                intercepted.incrementAndGet();
                task.run();
            })))
          .toList();

        assertThat(result).containsExactlyElementsOf(source);
        assertThat(intercepted.get()).isEqualTo(5);
    }

    @Test
    void shouldPropagateContextViaTaskDecorator() {
        var contextValue = new ThreadLocal<String>();
        var captured = new java.util.concurrent.CopyOnWriteArrayList<String>();

        contextValue.set("main-thread-value");
        var snapshot = contextValue.get();

        Stream.of(1, 2, 3)
          .collect(ParallelCollectors.parallel(i -> i, c -> c
            .taskDecorator(task -> () -> {
                contextValue.set(snapshot);
                captured.add(contextValue.get());
                try {
                    task.run();
                } finally {
                    contextValue.remove();
                }
            }), toList()))
          .join();

        assertThat(captured).hasSize(3).containsOnly("main-thread-value");
    }

    @Test
    void shouldRejectNullTaskDecorator() {
        assertThatThrownBy(() ->
          Stream.of(1).collect(ParallelCollectors.parallel(i -> i, c -> c
            .taskDecorator(null), toList())))
          .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRejectDuplicateTaskDecorator() {
        assertThatThrownBy(() ->
          Stream.of(1).collect(ParallelCollectors.parallel(i -> i, c -> c
            .taskDecorator(task -> task)
            .taskDecorator(task -> task), toList())))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("task decorator");
    }

    @Test
    void shouldCombineTaskDecoratorWithExecutorDecorator() {
        var executorDecoratorInvoked = new AtomicInteger();
        var taskDecoratorInvoked = new AtomicInteger();

        var result = Stream.of(1, 2, 3)
          .collect(ParallelCollectors.parallel(i -> i, c -> c
            .executorDecorator(exec -> task -> {
                executorDecoratorInvoked.incrementAndGet();
                exec.execute(task);
            })
            .taskDecorator(task -> () -> {
                taskDecoratorInvoked.incrementAndGet();
                task.run();
            }), toList()))
          .join();

        assertThat(result).containsExactlyInAnyOrder(1, 2, 3);
        assertThat(executorDecoratorInvoked.get()).isEqualTo(3);
        assertThat(taskDecoratorInvoked.get()).isEqualTo(3);
    }

    @TestFactory
    Stream<DynamicTest> shouldFailWhenDecoratedTaskThrowsBeforeRunningTask() {
        UnaryOperator<Runnable> failing = task -> () -> {
            throw new IllegalStateException("boom");
        };

        return Stream.of(
          failingCollector("parallel()", s -> s.collect(ParallelCollectors.parallel(i -> i, c -> c.executor(SILENT).taskDecorator(failing), toList())).join()),
          failingCollector("parallel() [parallelism(1)]", s -> s.collect(ParallelCollectors.parallel(i -> i, c -> c.executor(SILENT).taskDecorator(failing).parallelism(1), toList())).join()),
          failingCollector("parallel() [parallelism(2)]", s -> s.collect(ParallelCollectors.parallel(i -> i, c -> c.executor(SILENT).taskDecorator(failing).parallelism(2), toList())).join()),
          failingCollector("parallel() [parallelism(2), batching]", s -> s.collect(ParallelCollectors.parallel(i -> i, c -> c.executor(SILENT).taskDecorator(failing).parallelism(2).batching(), toList())).join()),
          failingCollector("parallelToStream() [parallelism(2)]", s -> s.collect(ParallelCollectors.parallelToStream(i -> i, c -> c.executor(SILENT).taskDecorator(failing).parallelism(2))).toList()),
          failingCollector("parallelToStream() [ordered, parallelism(2)]", s -> s.collect(ParallelCollectors.parallelToStream(i -> i, c -> c.executor(SILENT).taskDecorator(failing).ordered().parallelism(2))).toList()));
    }

    @TestFactory
    Stream<DynamicTest> shouldNotFailWhenDecoratedTaskThrowsAfterRunningTask() {
        return Stream.of(1, 2)
          .map(p -> dynamicTest("parallelism(%d)".formatted(p), () -> {
              var result = Stream.of(1, 2, 3, 4)
                .collect(ParallelCollectors.parallel(i -> i, c -> c.executor(SILENT).parallelism(p).taskDecorator(task -> () -> {
                    task.run();
                    throw new IllegalStateException("boom");
                }), toList()));

              assertThat(result.get(5, SECONDS)).containsExactly(1, 2, 3, 4);
          }));
    }

    @TestFactory
    Stream<DynamicTest> shouldNotFailWhenDecoratedTaskThrowsWhileHandedOffTaskIsRunning() {
        return Stream.of(1, 2)
          .map(p -> dynamicTest("parallelism(%d)".formatted(p), () -> {
              var mapperStarted = new CountDownLatch(1);
              var decoratorFailed = new CountDownLatch(1);
              Executor executor = task -> Thread.ofVirtual()
                .uncaughtExceptionHandler((t, e) -> decoratorFailed.countDown())
                .start(task);

              var result = Stream.of(42)
                .collect(ParallelCollectors.parallel(i -> {
                    mapperStarted.countDown();
                    awaitLatch(decoratorFailed);
                    return i;
                }, c -> c.executor(executor).parallelism(p).taskDecorator(task -> () -> {
                    Thread.ofVirtual().start(task);
                    awaitLatch(mapperStarted);
                    throw new IllegalStateException("boom");
                }), toList()));

              assertThat(result.get(5, SECONDS)).containsExactly(42);
          }));
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(5, SECONDS)) {
                throw new AssertionError("timed out");
            }
        } catch (InterruptedException e) {
            throw new AssertionError("unexpected interruption", e);
        }
    }

    private static DynamicTest failingCollector(String name, Function<Stream<Integer>, List<Integer>> collect) {
        return dynamicTest(name, () -> {
            var result = new CompletableFuture<List<Integer>>();
            Thread.ofVirtual().start(() -> {
                try {
                    result.complete(collect.apply(Stream.of(1, 2, 3, 4)));
                } catch (Throwable e) {
                    result.completeExceptionally(e);
                }
            });

            assertThatThrownBy(() -> result.get(5, SECONDS))
              .hasRootCauseInstanceOf(IllegalStateException.class)
              .hasRootCauseMessage("boom");
        });
    }
}
