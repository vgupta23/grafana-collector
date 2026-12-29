package dev.uptime;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

public class PollScheduler {
    private static final Logger log = LoggerFactory.getLogger(PollScheduler.class);

    private final PollerProperties properties;
    private final Checker checker;
    private final StatusReporter reporter;

    public PollScheduler(PollerProperties properties, Checker checker, StatusReporter reporter) {
        this.properties = properties;
        this.checker = checker;
        this.reporter = reporter;
    }

    @Scheduled(fixedRateString = "${poller.interval:5m}")
    public void pollAll() {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            properties.targets().forEach(target -> executor.execute(() -> poll(target)));
        }
    }

    @Scheduled(fixedRate = 1000)
    public void expire() {
        reporter.expire();
    }

    private void poll(PollerProperties.Target target) {
        Checker.CheckResult result;
        try {
            result = checker.check(URI.create(target.url()));
        } catch (RuntimeException e) {
            result = new Checker.CheckResult(false, e.toString(), Duration.ZERO);
        }
        log.info("{} {} ({}, {} ms)", target.name(), result.up() ? "UP" : "DOWN",
                result.detail(), result.elapsed().toMillis());
        reporter.record(target, result);
    }
}
