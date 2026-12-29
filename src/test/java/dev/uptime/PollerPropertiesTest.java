package dev.uptime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.uptime.PollerProperties.Target;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class PollerPropertiesTest {
    private static final Target OK = new Target("a", "http://example.test/");

    private static void rejects(Duration interval, Duration timeout, List<Target> targets, String message) {
        assertThatThrownBy(() -> new PollerProperties(interval, timeout, targets))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }

    @Test void defaults() {
        var p = new PollerProperties(null, null, List.of(OK));
        assertThat(p.interval()).isEqualTo(Duration.ofMinutes(5));
        assertThat(p.timeout()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test void rejectsEmptyList() {
        rejects(null, null, List.of(), "at least one");
        rejects(null, null, null, "at least one");
    }

    @Test void rejectsBlankName() { rejects(null, null, List.of(new Target(" ", "http://x.test")), "name"); }

    @Test void rejectsDuplicateName() { rejects(null, null, List.of(OK, OK), "duplicate"); }

    @Test void rejectsNonHttpUrl() {
        for (var url : new String[] {"ftp://x.test", "localhost:3000", "http://", "", null}) {
            rejects(null, null, List.of(new Target("a", url)), "url");
        }
    }

    @Test void rejectsTimeoutNotShorterThanInterval() {
        rejects(Duration.ofSeconds(10), Duration.ofSeconds(10), List.of(OK), "shorter");
    }
}
