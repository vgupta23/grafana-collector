# Uptime Collector Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** A Spring Boot poller that reports URL availability to a Grafana LGTM stack, with a dashboard.

**Architecture:** Scheduled concurrent polls write to a status holder; Micrometer gauges are registered while results are fresh and exported over OTLP every 15s to `lgtm`.

**Tech Stack:** Java 25, Spring Boot 4.2.1, Maven, `spring-boot-starter-opentelemetry`, `grafana/otel-lgtm:0.44.0`, Docker Compose.

**Spec:** `docs/superpowers/specs/2026-12-29-uptime-collector-design.md`

## Global Constraints

- Interval default `5m` (30s for testing), timeout `10s`, export step `15s`.
- Grafana on `127.0.0.1:3001`; OTLP not published.
- Gauges `uptime.up` (1/0) and `uptime.response.time` (ms), tags `target`, `url`.
- Status older than interval + timeout is unregistered (never 0, never stale).
- Not a git repository: no commit steps.
- Never read `secrets/`.

## Review Focus

- Response body that never ends: down at the deadline.
- Redirect to a 2xx: up.
- Poll throwing unexpectedly: other targets and later cycles continue.
- LGTM not ready at poller start: polling continues, export recovers.
- Duplicate or blank target name: startup fails with a clear message.

### Task 1: Poller service

**Files:** `pom.xml`, `src/main/java/dev/uptime/{Application,PollerProperties,HttpChecker,StatusReporter,PollScheduler}.java`, `src/main/resources/application.yml`, tests under `src/test/java/dev/uptime/`.

**Interfaces:**
- `record PollerProperties(Duration interval, Duration timeout, List<Target> targets)`, `record Target(String name, String url)`, prefix `poller`; compact constructor throws `IllegalArgumentException`.
- `record CheckResult(boolean up, String detail, Duration elapsed)`
- `HttpChecker(Duration timeout)`, `CheckResult check(URI url)`: never throws; `sendAsync(...).get(timeout)` then cancel; redirects followed.
- `StatusReporter(MeterRegistry, Duration maxAge, Clock)`, `void record(Target, CheckResult)`, `void expire()` (run every second).
- `PollScheduler.pollAll()`: fixed rate of interval, first at startup, one virtual thread per target, exceptions caught per target.

- [ ] Write failing tests: `HttpCheckerTest` (`up200`, `down500`, `downOnTimeout`, `downOnEndlessBody`, `downOnRefused`, `redirectTo200IsUp`), `PollerPropertiesTest` (defaults 5m/10s; rejects empty list, blank name, duplicate name, non-http URL, timeout >= interval), `StatusReporterTest` (nothing before first result; gauge 1 and 0; removed after maxAge with a mutable clock; returns on next result), `PollSchedulerTest.oneFailureDoesNotStopOthers`.
- [ ] Run `mvn -q test`; expect failure.
- [ ] Implement.
- [ ] Run `mvn test`; expect all pass.

### Task 2: Containers and config

**Files:** `Dockerfile` (maven:3 temurin-25 build, temurin:25-jre run, non-root, `SPRING_CONFIG_IMPORT=file:/config/poller.yml`), `.dockerignore`, `docker-compose.yml`, `config/poller.yml` (as in spec).

- [ ] `docker compose up -d --build`; expect `lgtm` and `poller` running, chatbot containers untouched.
- [ ] With interval 30s, query Prometheus through Grafana's datasource proxy (uid `prometheus`) for `uptime_up`; expect two series with value 1. Record the exact response-time metric name.

### Task 3: Dashboard, import script, README

**Files:** `grafana/dashboards/uptime.json`, `grafana/import-dashboard.sh`, `README.md`.

- Dashboard uid `uptime`, refresh 10s. Uptime: `avg(avg_over_time(uptime_up[$__range]))`. Monitored: `avg(clamp_max(count_over_time(uptime_up[$__range]) * 15 / $__range_s, 1))`. Current: `last_over_time(uptime_up[45s])`, no data shown as "no data".
- Script: POST `/api/dashboards/db` with `overwrite: true`; `GRAFANA_URL`, `GRAFANA_USER`, `GRAFANA_PASSWORD`; non-zero exit on failure.

- [ ] Run the script; expect success, and every panel query returns data.

### Task 4: End-to-end verification

- [ ] Add a temporary dead-port target; expect 0.
- [ ] Stop `ms-foundry-chatbot-api-1` for about a minute, then start; expect 1, 0, 1.
- [ ] Stop `poller`; expect the current-status query to be empty within 60s; start it.
- [ ] Remove the temporary target, set interval `5m`, restart, confirm values.
