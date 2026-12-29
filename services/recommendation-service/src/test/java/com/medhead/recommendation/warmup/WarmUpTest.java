package com.medhead.recommendation.warmup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Boucle de préchauffage en tâche de fond et indicateur {@code warmUp} du groupe readiness.
 */
@ExtendWith(OutputCaptureExtension.class)
class WarmUpTest {

    /** Préchauffage scripté : échoue les {@code failures} premières tentatives. */
    private static class Scripted extends WarmUp {

        final AtomicInteger attempts = new AtomicInteger();
        private final int failures;
        private final RuntimeException error;

        Scripted(String name, int failures, RuntimeException error) {
            super(name, Duration.ofMillis(100));
            this.failures = failures;
            this.error = error;
        }

        @Override
        protected void attempt() {
            if (attempts.incrementAndGet() <= failures) {
                throw error;
            }
        }
    }

    @Test
    void retriesUntilSuccessThenStopsForGood(CapturedOutput output) throws InterruptedException {
        Scripted warmUp = new Scripted("Fake", 3, new WarmUp.Failure("zone without a response in time"));

        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(warmUp::isWarm);
        await().atMost(Duration.ofSeconds(2)).until(warmUp::finished);

        assertThat(warmUp.attempts).hasValue(4);
        assertThat(output).contains("Fake not warmed up, retrying in 100 ms (zone without a response in time)")
                .contains("Fake warmed up");
        warmUp.start();
        Thread.sleep(300);
        assertThat(warmUp.attempts).hasValue(4);
    }

    @Test
    void anUnexpectedExceptionIsLoggedWithItsTypeOnly(CapturedOutput output) throws InterruptedException {
        Scripted warmUp = new Scripted("Fake", 1, new IllegalStateException("http://osrm/table/v1/0.1,51.5"));

        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(warmUp::isWarm);

        assertThat(output).contains("(IllegalStateException)").doesNotContain("51.5").doesNotContain("http://");
        warmUp.destroy();
    }

    @Test
    void destroyInterruptsABlockedAttempt() throws InterruptedException {
        CountDownLatch entered = new CountDownLatch(1);
        WarmUp blocked = new WarmUp("Blocked", Duration.ofMillis(100)) {
            @Override
            protected void attempt() throws InterruptedException {
                entered.countDown();
                Thread.sleep(Duration.ofMinutes(1));
            }
        };
        blocked.start();
        assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        long start = System.nanoTime();
        blocked.destroy();

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
        assertThat(blocked.finished()).isTrue();
        assertThat(blocked.isWarm()).isFalse();
    }

    @Test
    void theIndicatorIsOutOfServiceUntilEveryWarmUpHasSucceeded() throws InterruptedException {
        Scripted fast = new Scripted("OSRM", 0, null);
        CountDownLatch release = new CountDownLatch(1);
        WarmUp slow = new WarmUp("Kafka", Duration.ofMillis(100)) {
            @Override
            protected void attempt() throws InterruptedException {
                // Retenu jusqu'à la vérification : un préchauffage en attente garde la readiness hors service.
                release.await();
            }
        };
        WarmUpHealthIndicator indicator = new WarmUpHealthIndicator(List.of(fast, slow));

        var before = indicator.health();
        assertThat(before.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(before.getDetails()).containsEntry("pending", List.of("OSRM", "Kafka"));

        fast.start();
        slow.start();
        await().atMost(Duration.ofSeconds(5)).until(fast::isWarm);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(indicator.health().getDetails()).containsEntry("pending", List.of("Kafka"));

        release.countDown();
        await().atMost(Duration.ofSeconds(5)).until(slow::isWarm);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
        fast.destroy();
        slow.destroy();
    }

    @Test
    void anErrorOtherThanAVirtualMachineErrorIsLoggedAndRetried(CapturedOutput output) throws InterruptedException {
        Scripted warmUp = new Scripted("Fake", 1, null) {
            @Override
            protected void attempt() {
                if (attempts.incrementAndGet() == 1) {
                    throw new ExceptionInInitializerError("http://osrm/table/v1/0.1,51.5");
                }
            }
        };

        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(warmUp::isWarm);

        assertThat(output).contains("Fake not warmed up, retrying in 100 ms (ExceptionInInitializerError)")
                .doesNotContain("51.5");
        warmUp.destroy();
    }

    @Test
    void theRetryDelayMustBePositive() {
        assertThatIllegalArgumentException().isThrownBy(() -> new WarmUp("Zero", Duration.ZERO) {
            @Override
            protected void attempt() {
            }
        });
    }
}
