package com.example.debitcard.application;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Runs a call to the risk engine or DOPA under its time budget and a circuit breaker (Resilience4j).
 * Slow, failing or short-circuited calls become 503 dependency-unavailable with Retry-After.
 * Called outside any database transaction, so no connection is held while waiting.
 * Production adapters should also set the HTTP client's own connect/read timeouts below the budget.
 */
@Component
public class ExternalCallGuard {

    private final CircuitBreakerRegistry breakers;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final long retryAfterSeconds;

    public ExternalCallGuard(DebitCardProperties properties) {
        this.retryAfterSeconds = properties.external().retryAfterSeconds();
        this.breakers = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(properties.external().circuitOpenDuration())
                .build());
    }

    public <T> T call(String dependency, Duration budget, Supplier<T> call) {
        CircuitBreaker breaker = breakers.circuitBreaker(dependency);
        if (!breaker.tryAcquirePermission()) {
            throw new DependencyUnavailableException(dependency + " is unavailable. Nothing changed; retry with the same Idempotency-Key.",
                    retryAfterSeconds);
        }
        long start = System.nanoTime();
        CompletableFuture<T> future = CompletableFuture.supplyAsync(call, executor);
        try {
            T result = future.get(budget.toMillis(), TimeUnit.MILLISECONDS);
            breaker.onSuccess(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            return result;
        } catch (TimeoutException e) {
            future.cancel(true);
            breaker.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, e);
            throw new DependencyUnavailableException(dependency + " did not respond within " + budget.toSeconds()
                    + " seconds. Nothing changed; retry with the same Idempotency-Key.", retryAfterSeconds);
        } catch (ExecutionException e) {
            breaker.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, e.getCause());
            throw new DependencyUnavailableException(dependency + " failed. Nothing changed; retry with the same Idempotency-Key.",
                    retryAfterSeconds);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DependencyUnavailableException(dependency + " call was interrupted.", retryAfterSeconds);
        }
    }
}
