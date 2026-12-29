package dev.uptime;

import java.net.URI;
import java.time.Duration;

public interface Checker {
    record CheckResult(boolean up, String detail, Duration elapsed) {}

    CheckResult check(URI url);
}
