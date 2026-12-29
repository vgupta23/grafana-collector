package dev.uptime;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Holds the latest result per target; a target has gauges only while that result is fresh. */
public class StatusReporter {
    private static final class State {
        volatile double up;
        volatile double millis;
        Instant at;
        List<Meter> meters;
    }

    private final MeterRegistry registry;
    private final Duration maxAge;
    private final Clock clock;
    private final Map<String, State> states = new HashMap<>();

    public StatusReporter(MeterRegistry registry, Duration maxAge, Clock clock) {
        this.registry = registry;
        this.maxAge = maxAge;
        this.clock = clock;
    }

    public synchronized void record(PollerProperties.Target target, Checker.CheckResult result) {
        var state = states.computeIfAbsent(target.name(), name -> new State());
        state.up = result.up() ? 1 : 0;
        state.millis = result.elapsed().toNanos() / 1_000_000.0;
        state.at = clock.instant();
        if (state.meters == null) {
            state.meters = List.of(
                    Gauge.builder("uptime.up", state, s -> s.up)
                            .tags("target", target.name(), "url", target.url())
                            .register(registry),
                    Gauge.builder("uptime.response.time", state, s -> s.millis)
                            .tags("target", target.name(), "url", target.url())
                            .baseUnit("milliseconds")
                            .register(registry));
        }
    }

    public synchronized void expire() {
        var oldest = clock.instant().minus(maxAge);
        states.values().removeIf(state -> {
            if (!state.at.isBefore(oldest)) {
                return false;
            }
            state.meters.forEach(registry::remove);
            return true;
        });
    }
}
