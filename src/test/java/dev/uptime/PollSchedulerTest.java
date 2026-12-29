package dev.uptime;

import static org.assertj.core.api.Assertions.assertThat;

import dev.uptime.Checker.CheckResult;
import dev.uptime.PollerProperties.Target;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class PollSchedulerTest {
    @Test void oneFailureDoesNotStopOthers() {
        var properties = new PollerProperties(null, null,
                List.of(new Target("bad", "http://bad.test"), new Target("good", "http://good.test")));
        var registry = new SimpleMeterRegistry();
        var reporter = new StatusReporter(registry, Duration.ofMinutes(6), Clock.systemUTC());
        var scheduler = new PollScheduler(properties, url -> {
            if (url.getHost().startsWith("bad")) {
                throw new IllegalStateException("boom");
            }
            return new CheckResult(true, "200", Duration.ZERO);
        }, reporter);

        scheduler.pollAll();
        scheduler.pollAll();

        assertThat(registry.find("uptime.up").tag("target", "good").gauge().value()).isEqualTo(1);
        assertThat(registry.find("uptime.up").tag("target", "bad").gauge().value()).isZero();
    }
}
