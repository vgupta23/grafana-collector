# Uptime collector

A Spring Boot service polls the URLs in `config/poller.yml` and sends the results to a
Grafana LGTM stack over OTLP.

## Run

    docker compose up -d --build
    ./grafana/import-dashboard.sh

Dashboard: http://localhost:3001/d/uptime

Click a service name (or its timeline or response-time line) to see only that service.
The time dropdown (top right) offers 1 hour, 24 hours, 7 days, 30 days, 6 months and 1 year.
History is kept for 366 days (`PROMETHEUS_EXTRA_ARGS` in `docker-compose.yml`).

## Configure

Edit `config/poller.yml`, then `docker compose restart poller`.

| Setting | Default | Meaning |
|---|---|---|
| `poller.interval` | `5m` | Time between polls |
| `poller.timeout` | `10s` | Deadline for one poll; must be shorter than the interval |
| `poller.targets[]` | none | `name` (unique) and `url` |

Inside the container, reach services on this machine at `host.docker.internal`, not `localhost`.

## What the numbers mean

- **Up** is a 2xx response (after redirects) within the timeout. Anything else is down.
- **Uptime** is the share of *monitored* time a service was up.
- **Monitored** is how much of the selected range has data. Poller or stack downtime is
  unknown, not counted as down.
- A status is dropped, and shows "no data", if it is older than interval + timeout.
  A stopped poller shows "no data" within a minute.
- An outage shorter than the interval can fall between two polls.

## Stop

    docker compose down       # keeps history
    docker compose down -v    # also deletes history; re-import the dashboard afterwards

A removed or renamed target stays in the dashboard for time ranges that include its old data.

## Develop

    mvn test

Note: the LGTM image is a local development stack. It is bound to 127.0.0.1 and lets you
in without a login, so do not expose it on a network as is.
