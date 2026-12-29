# Security Code Review: `grafana-collector`

**Date:** 2026-12-29  
**Scope:** Full review of all application source files, tests, build files, container definitions, provisioning configs, shell scripts, and Grafana dashboard definitions in `/Users/vikramgupta/Workspace/grafana-collector`.

---

## Executive Summary

**Backdoor Assessment:** **None detected.**  
A manual inspection of every source file, configuration file, build script, container definition, and dashboard JSON found **no hidden backdoors**, obfuscated code, unexpected outbound endpoints, reverse shells, credential-harvesting routines, or malicious startup hooks. Outbound traffic from the application is limited strictly to:
- HTTP/HTTPS `GET` requests to user-configured target URLs in `config/poller.yml`.
- OpenTelemetry metrics exported to `http://lgtm:4318/v1/metrics` (`src/main/resources/application.yml`).
- Build-time Maven dependency resolution (`pom.xml` / `Dockerfile`).

**Overall Risk Posture:** **Low–Medium** (for its intended single-user localhost deployment).  
The codebase is small, clean, and well-structured (runs as non-root `USER 1000`, binds Grafana to `127.0.0.1`, discards HTTP response bodies, and mounts configs read-only). However, several security weaknesses and bugs should be addressed before using it in shared, untrusted, or network-exposed environments.

### Findings Summary

| ID | Title | Severity | Location |
|---|---|---|---|
| F-01 | SSRF via Unvalidated Targets and Automatic Redirect Following | Medium | `HttpChecker.java`, `PollerProperties.java`, `docker-compose.yml` |
| F-02 | Sensitive Data Exposure via URLs in Metric Labels and Logs | Medium | `StatusReporter.java`, `PollScheduler.java`, `uptime.json` |
| F-03 | Unauthenticated Grafana Access and Default/CLI-Exposed Credentials | Medium | `docker-compose.yml`, `grafana/import-dashboard.sh` |
| F-04 | Unsanitized `target.name`: Log Injection & PromQL Regex Interpolation | Low–Medium | `PollerProperties.java`, `PollScheduler.java`, `uptime-service.json` |
| F-05 | Missing Request-Level Timeout & Potential Resource Lingering | Low | `HttpChecker.java`, `PollScheduler.java` |
| F-06 | Plaintext OTLP Metrics Export Without Authentication | Low | `src/main/resources/application.yml` |
| F-07 | Floating Container Image Tags & Missing Container Hardening | Low | `Dockerfile`, `docker-compose.yml` |
| F-08 | Unbounded Target Concurrency & Duration Overflow Edge Case | Low | `PollScheduler.java`, `PollerProperties.java` |

---

## Detailed Findings

### F-01: SSRF via Unvalidated Targets and Automatic Redirect Following
- **Severity:** Medium
- **Files:**
  - [HttpChecker.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/HttpChecker.java#L18-L22)
  - [PollerProperties.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/PollerProperties.java#L28-L39)
  - [docker-compose.yml](file:///Users/vikramgupta/Workspace/grafana-collector/docker-compose.yml#L22-L23)

**Description:**  
`HttpChecker` builds its `HttpClient` with `.followRedirects(HttpClient.Redirect.NORMAL)`. This automatically follows `3xx` HTTP redirects to any destination HTTP/HTTPS URL (except HTTPS → HTTP downgrades). Additionally, `PollerProperties.isHttpUrl()` only verifies that the scheme is `http` or `https` and that a host is present—it does not restrict loopback, private RFC 1918, link-local (`169.254.169.254`), or internal Docker hostnames (`lgtm`, `host.docker.internal`).

**Threat Scenario / Impact:**  
A compromised or malicious external endpoint listed in `config/poller.yml` can respond with a `302` redirect targeting internal services inside the Docker network (e.g., Grafana/Prometheus/OTLP on `lgtm`), cloud metadata services (in cloud environments), or services on the host machine reachable via `host.docker.internal`. Although response bodies are discarded (limiting it to blind GET-based SSRF), the status code (`2xx` vs non-`2xx`) and response latency act as a side-channel oracle, and state-changing GET endpoints could still be triggered.

**Remediation:**
1. Change `.followRedirects(HttpClient.Redirect.NEVER)` unless redirect following is explicitly required (and if required, implement a manual redirect loop that validates each hop).
2. If monitoring only external services, resolve hostnames and reject private, loopback, link-local, and multicast IP ranges before issuing requests (including after DNS resolution to guard against DNS rebinding).
3. If monitoring local host services via `host.docker.internal` is intended, consider an explicit allowlist of permitted hosts/ports in `poller.yml`.

---

### F-02: Sensitive Data Exposure via URLs in Metric Labels and Logs
- **Severity:** Medium
- **Files:**
  - [StatusReporter.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/StatusReporter.java#L40-L46)
  - [PollScheduler.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/PollScheduler.java#L42-L43)
  - [uptime.json](file:///Users/vikramgupta/Workspace/grafana-collector/grafana/dashboards/uptime.json#L315-L328)

**Description:**  
`StatusReporter` attaches the raw `target.url()` as a metric tag (`url`) on both `uptime.up` and `uptime.response.time`. `PollerProperties.isHttpUrl()` does not forbid URL userinfo (`http://user:pass@host`) or query strings (`?token=...`). `docker-compose.yml` configures Prometheus retention for `366d`.

**Threat Scenario / Impact:**  
If a user configures a health-check endpoint containing Basic Auth credentials or a secret query parameter, those secrets are persisted in Prometheus TSDB for over a year and exposed in plaintext on the unauthenticated Grafana dashboard table (`URL` column). Any exception messages containing URLs can also appear in container logs via `String.valueOf(e.getCause())` in `HttpChecker.java` line 36.

**Remediation:**
1. Strip `userinfo`, `query`, and `fragment` components before attaching a URL as a metric label (or emit only `scheme://host:port/path`).
2. Reject URLs containing `uri.getUserInfo() != null` in `PollerProperties.isHttpUrl()`.
3. Sanitize or summarize exception details logged in `PollScheduler.poll()` / `HttpChecker.check()`.

---

### F-03: Unauthenticated Grafana Access and Default/CLI-Exposed Credentials
- **Severity:** Medium
- **Files:**
  - [docker-compose.yml](file:///Users/vikramgupta/Workspace/grafana-collector/docker-compose.yml#L4-L16)
  - [import-dashboard.sh](file:///Users/vikramgupta/Workspace/grafana-collector/grafana/import-dashboard.sh#L1-L12)
  - [uptime.yaml](file:///Users/vikramgupta/Workspace/grafana-collector/grafana/provisioning/uptime.yaml#L1-L8)

**Description:**  
- `grafana/otel-lgtm:0.44.0` enables anonymous Admin access by default. Although `docker-compose.yml` binds port `3000` to `127.0.0.1:${GRAFANA_PORT:-3001}`, any local process or user on the machine can read/edit dashboards (`allowUiUpdates: true`) and query Prometheus metrics without authenticating.
- `grafana/import-dashboard.sh` defaults to `admin:admin` and passes credentials directly on the `curl` command line (`-u "${GRAFANA_USER:-admin}:${GRAFANA_PASSWORD:-admin}"`), which exposes them in process listings (`ps`).
- When `GRAFANA_URL` is overridden to a remote host, the script does not enforce `https://`, which would transmit Basic Auth credentials in plaintext.

**Remediation:**
1. If used on a shared workstation or server, disable anonymous access and require authentication via Grafana environment variables (`GF_AUTH_ANONYMOUS_ENABLED=false`, `GF_SECURITY_ADMIN_PASSWORD=...`).
2. In `grafana/import-dashboard.sh`, pass credentials via stdin (`curl --config -`) or a `netrc` file instead of `-u`, and avoid silently falling back to `admin:admin` for non-localhost URLs.
3. Consider changing `allowUiUpdates: true` to `false` in `grafana/provisioning/uptime.yaml` so provisioned dashboards cannot be altered unexpectedly.

---

### F-04: Unsanitized `target.name`: Log Injection & PromQL Regex Interpolation
- **Severity:** Low–Medium
- **Files:**
  - [PollerProperties.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/PollerProperties.java#L20-L23)
  - [PollScheduler.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/PollScheduler.java#L42-L43)
  - [uptime-service.json](file:///Users/vikramgupta/Workspace/grafana-collector/grafana/dashboards/uptime-service.json#L95) (also lines 159, 211, 267, 344, 439, 448)

**Description:**  
- `PollerProperties` only checks that `target.name()` is non-null and non-blank (`!target.name().isBlank()`). No character allowlist or length limit is enforced.
- `PollScheduler.poll()` logs `target.name()` directly, allowing CR/LF or ANSI escape sequences in `config/poller.yml` to forge or corrupt log lines.
- `grafana/dashboards/uptime-service.json` interpolates the `$service` dashboard variable directly into PromQL regex matchers (`uptime_up{target=~"$service"}`). Because Grafana allows passing `?var-service=...` in the URL, regex metacharacters or unescaped quotes can alter the query scope (e.g., matching all targets) or cause query errors. Target names containing regex metacharacters (such as `.`, `*`, `+`, `[`) will also behave unexpectedly.

**Remediation:**
1. Restrict `target.name()` in `PollerProperties` to a safe character set and length, e.g., `^[a-zA-Z0-9._-]{1,64}$`.
2. Switch `uptime-service.json` PromQL queries from regex matching (`target=~"$service"`) to exact label matching (`target="$service"`) since `multi` and `includeAll` are both `false`.

---

### F-05: Missing Request-Level Timeout & Potential Resource Lingering
- **Severity:** Low
- **Files:**
  - [HttpChecker.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/HttpChecker.java#L27-L43)

**Description:**  
`HttpChecker` sets `.connectTimeout(timeout)` on `HttpClient` and calls `response.get(timeout.toMillis(), TimeUnit.MILLISECONDS)`, calling `response.cancel(true)` in the `finally` block. However, `HttpRequest.newBuilder(url).GET().build()` does not set `.timeout(timeout)`. In Java's `HttpClient` (especially with HTTP/1.1), cancelling the returned `CompletableFuture` alone does not always guarantee immediate teardown of the underlying socket when a server stalls mid-response.

**Remediation:**  
Add `.timeout(timeout)` to the `HttpRequest.Builder` in `HttpChecker.check()` so the client itself enforces an end-to-end request timeout and cleans up stalled connections reliably.

---

### F-06: Plaintext OTLP Metrics Export Without Authentication
- **Severity:** Low
- **Files:**
  - [application.yml](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/resources/application.yml#L9-L15)

**Description:**  
Metrics are exported over unencrypted HTTP (`http://lgtm:4318/v1/metrics`) without authentication headers. Within the local Docker Compose bridge network this is acceptable, but if overridden to send telemetry to a remote collector, metrics (and any labels they carry) are sent in cleartext.

**Remediation:**  
Document that `https://` and authentication headers must be configured if `management.otlp.metrics.export.url` is pointed outside the local Docker network.

---

### F-07: Floating Container Image Tags & Missing Container Hardening
- **Severity:** Low
- **Files:**
  - [Dockerfile](file:///Users/vikramgupta/Workspace/grafana-collector/Dockerfile#L1-L12)
  - [docker-compose.yml](file:///Users/vikramgupta/Workspace/grafana-collector/docker-compose.yml#L18-L27)

**Description:**  
- `Dockerfile` uses mutable image tags (`maven:3-eclipse-temurin-25`, `eclipse-temurin:25-jre`) without SHA-256 digests.
- `docker-compose.yml` pins `grafana/otel-lgtm:0.44.0` by tag only.
- While the `poller` container properly runs as `USER 1000`, it omits standard runtime hardening options (`read_only: true`, `cap_drop: [ALL]`, `security_opt: [no-new-privileges:true]`, and memory/CPU limits).

**Remediation:**  
Pin base images by `@sha256:...` digest for reproducible builds and supply-chain protection, and add `cap_drop: [ALL]`, `no-new-privileges:true`, `read_only: true` (with a `tmpfs: /tmp` if needed), and resource limits to the `poller` service.

---

### F-08: Unbounded Target Concurrency & Duration Overflow Edge Case
- **Severity:** Low
- **Files:**
  - [PollScheduler.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/PollScheduler.java#L23-L28)
  - [PollerProperties.java](file:///Users/vikramgupta/Workspace/grafana-collector/src/main/java/dev/uptime/PollerProperties.java#L14-L18)

**Description:**  
- `PollScheduler.pollAll()` launches one virtual thread per configured target with no concurrency cap. A very large `poller.yml` could open thousands of simultaneous outbound sockets.
- `PollerProperties` checks `timeout.isPositive()` and `timeout.compareTo(interval) < 0`, but does not enforce sensible upper bounds. Extremely large `Duration` values can trigger `ArithmeticException` when `timeout.toMillis()` is called in `HttpChecker`.

**Remediation:**  
Consider enforcing a reasonable maximum target count/concurrency semaphore and upper bounds for `interval` and `timeout` in `PollerProperties`.
