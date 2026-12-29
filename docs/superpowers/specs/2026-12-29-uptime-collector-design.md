# Uptime collector: design

Status: approved 2026-12-29; updated after reviewer check

Items marked **(my call)** were not discussed; change any of them.

## Intent

Show the availability of application UIs and services as uptime on a Grafana
dashboard. A Spring Boot service polls a configured list of URLs and sends the
results to a Grafana LGTM stack. Both run as containers in Docker Desktop.

## Goals

- Read the list of URLs and the poll interval from a config file.
- Poll every 5 minutes by default; 30 seconds for testing.
- Send 1 when a service is up and 0 when it is down.
- Send response time as well.
- A dashboard built on this data, saved in the repo with an import script.
- Prove it against the local chatbot with at least two real polls, then take it
  through an outage and recovery.

## Non-goals

- Alerting and notifications.
- Login, custom headers, request bodies, or checking page content.
- A UI or API for editing the URL list. Changes need a poller restart.
- Running anywhere other than this machine's Docker Desktop.

## Anti-goals

- An outage that shows up only as a gap, or not at all.
- A down service counted as up because the last good value lingered.
- Disturbing the running chatbot containers, apart from the agreed test below.

## Constraints

- Port 3000 (chatbot UI), 8000 (chatbot API), 5050 and 5432 are in use.
- From a container, the host is `host.docker.internal`, not `localhost`.
- Java 25 and Maven 3.10 are installed locally.

## Approaches

| | How | Trade-off |
|---|---|---|
| **A (chosen)** | Push over OTLP to the collector inside LGTM, stored in Prometheus | No stack changes; values are sent on a timer |
| B | Prometheus scrapes the poller | Easy to inspect; needs stack configuration and the poller sends nothing |
| C | One log line per poll to Loki | Full per-poll record; awkward, slower uptime queries |

A was chosen because uptime is a number over time and it matches "send to the
Grafana collector".

## Design

### Containers

One `docker-compose.yml` with two services:

- `lgtm`: `grafana/otel-lgtm`, pinned to a specific version **(my call)**.
  Grafana is published on `127.0.0.1:3001`. Data is kept in a named volume so
  history survives restarts **(my call)**. OTLP stays on the compose network.
- `poller`: built from this repo with a multi-stage Dockerfile. No published
  ports.

### Config file

`config/poller.yml`, mounted into the poller, so edits need only a restart.

```yaml
poller:
  interval: 5m        # 30s for testing
  timeout: 10s
  targets:
    - name: chatbot-ui
      url: http://host.docker.internal:3000/
    - name: chatbot-api
      url: http://host.docker.internal:8000/api/readyz
```

Adding the API target is **(my call)**: the UI page can load while the API is
down. `/api/readyz` returned 200 today.

The poller refuses to start, with a clear message, if the list is empty, a name
is repeated, a URL is invalid, or the timeout is not shorter than the interval.

### Polling

- HTTP GET to each target, concurrently, once at startup and then every interval.
- Up means a 2xx response within the timeout, after following redirects
  **(my call)**. Anything else, including connection and TLS errors, is down.
- Each result is logged: target, up or down, status or error, duration.
- One failing target never stops the others.

Each poll has a hard overall deadline equal to the timeout, and an error in one
poll never stops the schedule.

### Freshness

A status is reported only while the target's last completed poll is younger than
interval + timeout. After that it is reported as unknown (no value), never as 0 or
as the old value. Dashboard queries use a 45s window, so a stopped poller shows
"no data" within a minute instead of Prometheus's default 5 minutes.

### Data sent

Using Spring Boot's Micrometer OTLP support. Per target, labelled with `target`
(the name) and `url`:

- up/down status: 1 or 0
- response time of the latest poll, including failed ones **(my call)**

Nothing is reported for a target until its first poll finishes. Values are sent
every 15 seconds whatever the poll interval, so each result holds until the next
poll and panels don't go blank between 5-minute polls **(my call)**. This settles
the timer catch raised with approach A.

If the stack is unreachable, the poller keeps polling and logs the failure.
Results from that period are lost.

### Uptime definition

Uptime % = average of the status value over the dashboard's selected time range.
With a fixed interval this equals the share of successful polls. Time when the
poller was not running is left out, not counted as down. A "monitored %" figure
next to uptime shows how much of the selected range actually has data, so the
anti-goal about hidden outages applies to the time the collector was running. A very short outage
between two polls is not seen.

### Dashboard

```
[ Overall uptime % ]  [ Monitored % ]  [ Services up n/m ]
[ Per service: name | URL | status now | uptime % ]
[ Up/down timeline per service ]
[ Response time per service ]
```

- `grafana/dashboards/uptime.json`: the dashboard.
- `grafana/import-dashboard.sh`: imports or updates it through Grafana's HTTP
  API. Defaults to `http://localhost:3001` and the stack's local default login;
  both can be overridden with environment variables.

Importing is done with the script, not automatically at startup **(my call)**.

## Testing

- Automated tests for up, down (error status, timeout, refused connection),
  config validation, the values reported, and a stalled poll turning unknown.
- End to end with a 30s interval: at least two polls visible in Prometheus and on
  the dashboard for both targets.
- Outage check: point a temporary third target at an unused port and confirm it
  reads 0. To show recovery on a real service, stop and restart
  `ms-foundry-chatbot-api-1` for about a minute **(my call, skip if you'd rather
  I left it alone)**.
- Stop the poller and confirm the dashboard shows "no data", not the last value.
- Afterwards, the interval goes back to 5m and the temporary target is removed.
  Test history is kept; the README says how to clear it.

## Deliverables

Poller source and tests, Dockerfile, compose file, config file, dashboard JSON,
import script, and a README covering start, configure, import and stop.

## Left to the builder

Package layout, Spring Boot and image versions (current stable), HTTP client,
exact metric names (checked in Prometheus before writing the dashboard queries),
and dashboard styling.
