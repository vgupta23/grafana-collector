package dev.uptime;

import static org.assertj.core.api.Assertions.assertThat;

import dev.uptime.Checker.CheckResult;
import dev.uptime.PollerProperties.Target;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class StatusReporterTest {
    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MutableClock clock = new MutableClock();
    private final StatusReporter reporter = new StatusReporter(registry, Duration.ofSeconds(40), clock);
    private final Target target = new Target("a", "http://a.test/");

    private Gauge gauge(String name) {
        return registry.find(name).tags("target", "a", "url", "http://a.test/").gauge();
    }

    private void record(boolean up, long millis) {
        reporter.record(target, new CheckResult(up, "x", Duration.ofMillis(millis)));
    }

    @Test void nothingBeforeFirstResult() { assertThat(registry.getMeters()).isEmpty(); }

    @Test void reportsUpThenDownWithResponseTime() {
        record(true, 12);
        assertThat(gauge("uptime.up").value()).isEqualTo(1);
        assertThat(gauge("uptime.response.time").value()).isEqualTo(12);
        record(false, 900);
        assertThat(gauge("uptime.up").value()).isZero();
        assertThat(gauge("uptime.response.time").value()).isEqualTo(900);
    }

    @Test void stalledPollBecomesUnknownThenReturns() {
        record(true, 12);
        clock.now = clock.now.plusSeconds(40);
        reporter.expire();
        assertThat(gauge("uptime.up")).isNotNull();
        clock.now = clock.now.plusSeconds(1);
        reporter.expire();
        assertThat(registry.getMeters()).isEmpty();
        record(false, 5);
        assertThat(gauge("uptime.up").value()).isZero();
    }
}
