# Uptime collector

Checks a list of web addresses on a schedule and shows on a Grafana dashboard whether each
one is up, how often it has been down and how fast it answers.

Everything runs in Docker. You do **not** need to install Java, Maven or Grafana, and the
only file you need to edit is the list of addresses.

## Install and run

### 1. Install Docker

Install [Docker Desktop](https://www.docker.com/products/docker-desktop/) (Windows, macOS or
Linux), start it, and wait until it says it is running. To check, open a terminal
(Terminal on macOS, PowerShell on Windows) and run:

    docker compose version

A version number means you are ready.

### 2. Download the project

With Git:

    git clone https://github.com/vgupta23/grafana-collector.git
    cd grafana-collector

Without Git: on the [project page](https://github.com/vgupta23/grafana-collector) choose
**Code > Download ZIP**, unzip it, and open a terminal in the unzipped folder
(`grafana-collector-main`).

### 3. Enter your addresses

Open `config/poller.yml` in any text editor and replace the example targets with yours:

```yaml
  targets:
    - name: my-website
      url: https://www.example.com/
    - name: my-local-api
      url: http://host.docker.internal:8080/health
```

- Each `name` must be different.
- Keep the indentation exactly as shown, using spaces, not tabs.
- For a service on **your own computer**, write `host.docker.internal` where you would
  normally write `localhost`.
- A service counts as **up** only if it answers with a success code (2xx) within 10 seconds.
  A page that requires a login will usually show as down, so use a health-check address.

### 4. Start it

In the project folder:

    docker compose up -d --build

The first run downloads the required software (a few gigabytes) and can take a few minutes.

### 5. Open the dashboard

Go to **http://localhost:3001/d/uptime**

The dashboard is already installed. Give it about a minute to show the first results. No
login is needed to view it.

- Click a service name to see only that service. **All services** takes you back.
- Use the time dropdown (top right) to choose 1 hour, 24 hours, 7 days, 30 days, 6 months
  or 1 year.

History starts when you first start the project, so long ranges look mostly empty at first.

## Everyday use

| To do this | Run |
|---|---|
| Apply changes to `config/poller.yml` | `docker compose restart poller` |
| See what is being checked, live | `docker compose logs -f poller` (Ctrl+C to leave) |
| Check that it is running | `docker compose ps` |
| Stop (history is kept) | `docker compose down` |
| Start again | `docker compose up -d` |
| Update after downloading a newer version | `docker compose up -d --build` |
| Stop and **permanently delete all history** | `docker compose down -v` |

It restarts by itself when Docker starts, unless you stopped it with `down`. Nothing is
collected while the computer is asleep or Docker is closed.

## Troubleshooting

**A service shows DOWN but works in my browser.** Run `docker compose logs poller` and read the
reason at the end of the line:

| Reason | What to do |
|---|---|
| `ConnectException` | For a service on your computer, use `host.docker.internal`, not `localhost`. Check the port. |
| `HTTP 401` or `HTTP 403` | The address needs a login. Use one that does not. |
| `HTTP 404` | The path is wrong. |
| `timed out` | The service took longer than `timeout`. |

On Linux, a service that only listens on `127.0.0.1` cannot be reached from a container.

**The poller keeps restarting.** There is a mistake in `config/poller.yml`. Run
`docker compose logs poller` and look for the message naming the problem, such as a duplicate
name or an invalid URL.

**"port is already allocated".** Something else uses port 3001. Pick another one:

    # macOS / Linux
    GRAFANA_PORT=3002 docker compose up -d
    # Windows PowerShell
    $env:GRAFANA_PORT="3002"; docker compose up -d

Then open http://localhost:3002/d/uptime. Set it again each time you run `up`.

**The dashboard says "no data".** Wait a minute, then check `docker compose ps`: both `lgtm` and
`poller` should be running.

## Reference

### Settings (`config/poller.yml`)

| Setting | Default | Meaning |
|---|---|---|
| `poller.interval` | `5m` | Time between checks |
| `poller.timeout` | `10s` | Longest one check may take; shorter than the interval |
| `poller.targets` | none | List of `name` and `url` |

### What the numbers mean

- **Uptime** is the share of *monitored* time a service was up.
- **Monitored** is how much of the selected time range has data. Time when this project was
  not running is unknown, not counted as down.
- An outage that starts and ends between two checks is not seen.

### How it works

A Spring Boot service (`poller`) checks the addresses and sends the results to the
[Grafana LGTM stack](https://github.com/grafana/docker-otel-lgtm) (`lgtm`). History is kept for
366 days.

### Security

This setup is for use on your own computer. The dashboard is reachable only from that
computer and needs no login. Do not expose it to a network as it is.

### For developers

`mvn test` runs the tests (Java 25 and Maven). `grafana/import-dashboard.sh` pushes dashboard
edits into an already running Grafana.
