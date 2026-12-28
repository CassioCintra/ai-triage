package io.github.cassiocintra.ai_triage.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class BackgroundConfigTest {

    private final ThreadPoolTaskExecutor executor = new BackgroundConfig().backgroundExecutor();

    @BeforeEach
    void start() {
        executor.initialize();
    }

    @AfterEach
    void stop() {
        MDC.clear();
        executor.shutdown();
    }

    @Test
    void shouldRunOneTaskAtATime() throws Exception {
        var running = new AtomicInteger();
        var highest = new AtomicInteger();
        var done = new CountDownLatch(5);
        for (var i = 0; i < 5; i++) {
            executor.execute(() -> {
                highest.accumulateAndGet(running.incrementAndGet(), Math::max);
                sleepBriefly();
                running.decrementAndGet();
                done.countDown();
            });
        }

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(highest).hasValue(1);
    }

    @Test
    void shouldKeepCorrelatorOnlyDuringTheTask() throws Exception {
        MDC.put("correlator", "abc");
        var first = new CompletableFuture<String>();
        executor.execute(() -> first.complete(MDC.get("correlator")));
        MDC.clear();
        var second = new CompletableFuture<List<String>>();
        executor.execute(() -> second.complete(new ArrayList<>(Arrays.asList(MDC.get("correlator")))));

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("abc");
        assertThat(second.get(5, TimeUnit.SECONDS)).containsOnlyNulls();
    }

    @Test
    void shouldRejectTaskWhenQueueIsFull() {
        var release = new CountDownLatch(1);
        try {
            assertThatThrownBy(() -> {
                for (var i = 0; i < 50; i++) executor.execute(() -> awaitQuietly(release));
            }).isInstanceOf(RejectedExecutionException.class);
        } finally {
            release.countDown();
        }
    }

    @Test
    void shouldNotDelayShutdownWhenTaskIsRunning() throws Exception {
        var context = new AnnotationConfigApplicationContext(BackgroundConfig.class);
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        context.getBean(ThreadPoolTaskExecutor.class).execute(() -> {
            started.countDown();
            try {
                Thread.sleep(Duration.ofSeconds(20));
            } catch (InterruptedException ex) {
                interrupted.countDown();
            }
        });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        assertTimeoutPreemptively(Duration.ofSeconds(3), context::close);
        assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
    }

    private static void sleepBriefly() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
