package dev.uptime;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class HttpChecker implements Checker {
    private final Duration timeout;
    private final HttpClient client;

    public HttpChecker(Duration timeout) {
        this.timeout = timeout;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(timeout)
                .build();
    }

    @Override
    public CheckResult check(URI url) {
        long start = System.nanoTime();
        // get() bounds the whole exchange, including a body that never ends.
        var response = client.sendAsync(HttpRequest.newBuilder(url).GET().build(), BodyHandlers.discarding());
        try {
            int status = response.get(timeout.toMillis(), TimeUnit.MILLISECONDS).statusCode();
            return result(status / 100 == 2, "HTTP " + status, start);
        } catch (TimeoutException e) {
            return result(false, "timed out after " + timeout.toMillis() + " ms", start);
        } catch (ExecutionException e) {
            return result(false, String.valueOf(e.getCause()), start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return result(false, "interrupted", start);
        } finally {
            response.cancel(true);
        }
    }

    private static CheckResult result(boolean up, String detail, long start) {
        return new CheckResult(up, detail, Duration.ofNanos(System.nanoTime() - start));
    }
}
