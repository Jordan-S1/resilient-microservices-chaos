package com.distributedsystems.client.controller;

import com.distributedsystems.client.service.ResilientBackendClient;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Controller for Part B - Resilience Pattern Experiments
 */
@RestController
@RequestMapping("/api/resilience")
public class ResilienceController {
    private static final Logger logger = LoggerFactory.getLogger(ResilienceController.class);

    private final ResilientBackendClient resilientClient;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;

    public ResilienceController(ResilientBackendClient resilientClient,
                                CircuitBreakerRegistry circuitBreakerRegistry,
                                RetryRegistry retryRegistry) {
        this.resilientClient = resilientClient;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
    }

    /**
     * Test Circuit Breaker pattern
     */
    @GetMapping("/circuit-breaker")
    public ResponseEntity<Map<String, Object>> testCircuitBreaker() {
        logger.info("Testing Circuit Breaker pattern");

        try {
            Map<String, Object> backendData = resilientClient.fetchDataWithCircuitBreaker();

            Map<String, Object> response = new HashMap<>();
            response.put("pattern", "Circuit Breaker");
            response.put("timestamp", LocalDateTime.now().toString());
            response.put("backendData", backendData);
            response.put("circuitBreakerState", getCircuitBreakerState());
            response.put("status", "success");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Circuit Breaker test failed: {}", e.getMessage());
            return createErrorResponse("Circuit Breaker", e);
        }
    }

    /**
     * Test Retry pattern with exponential backoff
     */
    @GetMapping("/retry")
    public ResponseEntity<Map<String, Object>> testRetry() {
        logger.info("Testing Retry pattern with exponential backoff");

        try {
            Map<String, Object> backendData = resilientClient.fetchDataWithRetry();

            Map<String, Object> response = new HashMap<>();
            response.put("pattern", "Retry with Exponential Backoff");
            response.put("timestamp", LocalDateTime.now().toString());
            response.put("backendData", backendData);
            response.put("retryMetrics", getRetryMetrics());
            response.put("status", "success");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Retry test failed: {}", e.getMessage());
            return createErrorResponse("Retry", e);
        }
    }

    /**
     * Run multiple requests to test circuit breaker behavior
     */
    @GetMapping("/test-circuit-breaker-multiple")
    public ResponseEntity<Map<String, Object>> testCircuitBreakerMultiple(
            @RequestParam(defaultValue = "10") int count) {

        logger.info("Testing Circuit Breaker with {} calls", count);

        int successCount = 0;
        int failureCount = 0;
        int fallbackCount = 0;
        long totalDuration = 0;

        for (int i = 0; i < count; i++) {
            try {
                long start = System.currentTimeMillis();
                Map<String, Object> result = resilientClient.fetchDataWithCircuitBreaker();
                long duration = System.currentTimeMillis() - start;
                totalDuration += duration;

                // Check if it's a fallback response
                if (result.containsKey("fallback") && (Boolean) result.get("fallback")) {
                    fallbackCount++;
                    logger.info("Call {} used fallback (circuit may be open)", i + 1);
                } else {
                    successCount++;
                    logger.info("Call {} succeeded in {}ms", i + 1, duration);
                }

            } catch (Exception e) {
                failureCount++;
                logger.error("Call {} failed: {}", i + 1, e.getMessage());
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("totalCalls", count);
        response.put("successCount", successCount);
        response.put("fallbackCount", fallbackCount);
        response.put("failureCount", failureCount);
        response.put("averageDuration", (successCount + fallbackCount) > 0 ?
                totalDuration / (successCount + fallbackCount) : 0);
        response.put("circuitBreakerState", getCircuitBreakerState());
        response.put("circuitBreakerMetrics", getCircuitBreakerMetrics());

        return ResponseEntity.ok(response);
    }

    /**
     * Get Circuit Breaker state and metrics
     */
    @GetMapping("/circuit-breaker-state")
    public ResponseEntity<Map<String, Object>> getCircuitBreakerInfo() {
        Map<String, Object> response = new HashMap<>();
        response.put("state", getCircuitBreakerState());
        response.put("metrics", getCircuitBreakerMetrics());
        response.put("timestamp", LocalDateTime.now().toString());

        return ResponseEntity.ok(response);
    }

    /**
     * Reset Circuit Breaker to CLOSED state
     */
    @PostMapping("/circuit-breaker-reset")
    public ResponseEntity<Map<String, String>> resetCircuitBreaker() {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("backendService");
        circuitBreaker.transitionToClosedState();

        logger.info("Circuit Breaker manually reset to CLOSED state");

        Map<String, String> response = new HashMap<>();
        response.put("message", "Circuit Breaker reset to CLOSED state");
        response.put("newState", circuitBreaker.getState().toString());
        response.put("timestamp", LocalDateTime.now().toString());

        return ResponseEntity.ok(response);
    }

    /**
     * Get Retry metrics
     */
    @GetMapping("/retry-metrics")
    public ResponseEntity<Map<String, Object>> getRetryInfo() {
        Map<String, Object> response = new HashMap<>();
        response.put("metrics", getRetryMetrics());
        response.put("timestamp", LocalDateTime.now().toString());

        return ResponseEntity.ok(response);
    }

    // Helper methods

    private String getCircuitBreakerState() {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("backendService");
        return circuitBreaker.getState().toString();
    }

    private Map<String, Object> getCircuitBreakerMetrics() {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("backendService");
        CircuitBreaker.Metrics metrics = circuitBreaker.getMetrics();

        Map<String, Object> metricsMap = new HashMap<>();
        metricsMap.put("failureRate", String.format("%.2f%%", metrics.getFailureRate()));
        metricsMap.put("numberOfSuccessfulCalls", metrics.getNumberOfSuccessfulCalls());
        metricsMap.put("numberOfFailedCalls", metrics.getNumberOfFailedCalls());
        metricsMap.put("numberOfNotPermittedCalls", metrics.getNumberOfNotPermittedCalls());

        return metricsMap;
    }

    private Map<String, Object> getRetryMetrics() {
        Retry retry = retryRegistry.retry("backendService");
        Retry.Metrics metrics = retry.getMetrics();

        Map<String, Object> metricsMap = new HashMap<>();
        metricsMap.put("numberOfSuccessfulCallsWithoutRetry",
                metrics.getNumberOfSuccessfulCallsWithoutRetryAttempt());
        metricsMap.put("numberOfSuccessfulCallsWithRetry",
                metrics.getNumberOfSuccessfulCallsWithRetryAttempt());
        metricsMap.put("numberOfFailedCallsWithoutRetry",
                metrics.getNumberOfFailedCallsWithoutRetryAttempt());
        metricsMap.put("numberOfFailedCallsWithRetry",
                metrics.getNumberOfFailedCallsWithRetryAttempt());

        return metricsMap;
    }

    private ResponseEntity<Map<String, Object>> createErrorResponse(String pattern, Exception e) {
        Map<String, Object> errorResponse = new HashMap<>();
        errorResponse.put("pattern", pattern);
        errorResponse.put("timestamp", LocalDateTime.now().toString());
        errorResponse.put("status", "error");
        errorResponse.put("error", e.getMessage());
        errorResponse.put("message", "Request failed even with resilience patterns");

        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(errorResponse);
    }
}
