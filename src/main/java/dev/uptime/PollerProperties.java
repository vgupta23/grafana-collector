package dev.uptime;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("poller")
public record PollerProperties(Duration interval, Duration timeout, List<Target> targets) {
    public record Target(String name, String url) {}

    public PollerProperties {
        interval = interval == null ? Duration.ofMinutes(5) : interval;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
        require(timeout.isPositive(), "poller.timeout must be positive");
        require(timeout.compareTo(interval) < 0, "poller.timeout must be shorter than poller.interval");
        require(targets != null && !targets.isEmpty(), "poller.targets needs at least one entry");
        var names = new HashSet<String>();
        for (var target : targets) {
            require(target.name() != null && !target.name().isBlank(), "every target needs a name");
            require(names.add(target.name()), "duplicate target name: " + target.name());
            require(isHttpUrl(target.url()), "invalid url for target " + target.name() + ": " + target.url());
        }
        targets = List.copyOf(targets);
    }

    private static boolean isHttpUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            var uri = URI.create(url);
            return uri.getHost() != null
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
