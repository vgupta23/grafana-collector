package dev.uptime;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import io.micrometer.core.instrument.MeterRegistry;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(PollerProperties.class)
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    @Bean
    Checker checker(PollerProperties properties) {
        return new HttpChecker(properties.timeout());
    }

    @Bean
    StatusReporter statusReporter(MeterRegistry registry, PollerProperties properties) {
        return new StatusReporter(registry, properties.interval().plus(properties.timeout()), Clock.systemUTC());
    }

    @Bean
    PollScheduler pollScheduler(PollerProperties properties, Checker checker, StatusReporter reporter) {
        return new PollScheduler(properties, checker, reporter);
    }
}
