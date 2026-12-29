package dev.uptime;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpCheckerTest {
    private final HttpChecker checker = new HttpChecker(Duration.ofSeconds(1));
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/ok", x -> { x.sendResponseHeaders(200, -1); x.close(); });
        server.createContext("/err", x -> { x.sendResponseHeaders(500, -1); x.close(); });
        server.createContext("/moved", x -> {
            x.getResponseHeaders().add("Location", "/ok");
            x.sendResponseHeaders(302, -1);
            x.close();
        });
        server.createContext("/slow", x -> { sleep(); x.sendResponseHeaders(200, -1); x.close(); });
        server.createContext("/endless", x -> {
            x.sendResponseHeaders(200, 0);
            x.getResponseBody().write('a');
            x.getResponseBody().flush();
            sleep();
            x.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Checker.CheckResult check(String path) {
        return checker.check(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path));
    }

    @Test void up200() { assertThat(check("/ok").up()).isTrue(); }

    @Test void down500() {
        assertThat(check("/err").up()).isFalse();
        assertThat(check("/err").detail()).contains("500");
    }

    @Test void downOnTimeout() { assertThat(check("/slow").up()).isFalse(); }

    @Test void downOnEndlessBody() {
        var result = check("/endless");
        assertThat(result.up()).isFalse();
        assertThat(result.elapsed()).isLessThan(Duration.ofSeconds(2));
    }

    @Test void downOnRefused() throws IOException {
        int port;
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        assertThat(checker.check(URI.create("http://127.0.0.1:" + port)).up()).isFalse();
    }

    @Test void redirectTo200IsUp() { assertThat(check("/moved").up()).isTrue(); }
}
