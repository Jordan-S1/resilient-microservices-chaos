package com.distributedsystems.client.service;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.HttpServerErrorException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Resilient Backend Client with Circuit Breaker and Retry patterns
 * This demonstrates resilience patterns for Part B of Lab 3
 */
@Service
public class ResilientBackendClient {
    private static final Logger logger = LoggerFactory.getLogger(ResilientBackendClient.class);
    private static final String BACKEND_SERVICE = "backendService";

    private final RestTemplate restTemplate;
    private final String backendUrl;

    public ResilientBackendClient(RestTemplate restTemplate,
                                  @Value("${backend.url:http://backend-service:8080}") String backendUrl) {
        this.restTemplate = restTemplate;
        this.backendUrl = backendUrl;
    }

    /**
     * Calls backend with Circuit Breaker pattern
     * Circuit breaker will open after threshold failures and prevent further calls
     */
    @CircuitBreaker(name = BACKEND_SERVICE, fallbackMethod = "fetchDataFallback")
    public Map<String, Object> fetchDataWithCircuitBreaker() {
        String url = backendUrl + "/api/data";
        logger.info("[Circuit Breaker] Calling backend service at: {}", url);

        try {
            long startTime = System.currentTimeMillis();
            @SuppressWarnings("unchecked")
            Map<String, Object> response = restTemplate.getForObject(url, Map.class);
            long duration = System.currentTimeMillis() - startTime;

            logger.info("[Circuit Breaker] Backend call successful. Duration: {}ms", duration);
            return response;

        } catch (HttpServerErrorException e) {
            logger.error("[Circuit Breaker] Backend returned error: {} - {}",
                    e.getStatusCode(), e.getResponseBodyAsString());
            throw new RuntimeException("Backend service error: " + e.getStatusCode(), e);

        } catch (ResourceAccessException e) {
            logger.error("[Circuit Breaker] Failed to reach backend service: {}", e.getMessage());
            throw new RuntimeException("Backend service unavailable", e);
        }
    }

    /**
     * Fallback method for Circuit Breaker
     * This is called when circuit is OPEN or when an exception occurs
     */
    @SuppressWarnings("unused")
    private Map<String, Object> fetchDataFallback(Exception e) {
        logger.warn("[Circuit Breaker] FALLBACK triggered due to: {}", e.getMessage());

        Map<String, Object> fallbackResponse = new HashMap<>();
        fallbackResponse.put("message", "Service temporarily unavailable - using cached/fallback data");
        fallbackResponse.put("timestamp", LocalDateTime.now().toString());
        fallbackResponse.put("fallback", true);
        fallbackResponse.put("reason", e.getClass().getSimpleName());
        fallbackResponse.put("data", "Fallback data - backend service is currently unavailable");

        return fallbackResponse;
    }

    /**
     * Calls backend with Retry pattern (with exponential backoff and jitter)
     * Will automatically retry on transient failures
     */
    @Retry(name = BACKEND_SERVICE, fallbackMethod = "fetchDataRetryFallback")
    public Map<String, Object> fetchDataWithRetry() {
        String url = backendUrl + "/api/data";
        logger.info("[Retry] Attempting to call backend service at: {}", url);

        try {
            long startTime = System.currentTimeMillis();
            @SuppressWarnings("unchecked")
            Map<String, Object> response = restTemplate.getForObject(url, Map.class);
            long duration = System.currentTimeMillis() - startTime;

            logger.info("[Retry] Backend call successful. Duration: {}ms", duration);
            return response;

        } catch (HttpServerErrorException e) {
            logger.warn("[Retry] Backend returned error: {} - Will retry if configured",
                    e.getStatusCode());
            throw new RuntimeException("Backend service error: " + e.getStatusCode(), e);

        } catch (ResourceAccessException e) {
            logger.warn("[Retry] Failed to reach backend service - Will retry if configured");
            throw new RuntimeException("Backend service unavailable", e);
        }
    }

    /**
     * Fallback method for Retry pattern
     * Called after all retry attempts are exhausted
     */
    @SuppressWarnings("unused")
    private Map<String, Object> fetchDataRetryFallback(Exception e) {
        logger.error("[Retry] All retry attempts EXHAUSTED. Fallback triggered. Error: {}",
                e.getMessage());

        Map<String, Object> fallbackResponse = new HashMap<>();
        fallbackResponse.put("message", "Service unavailable after multiple retry attempts");
        fallbackResponse.put("timestamp", LocalDateTime.now().toString());
        fallbackResponse.put("fallback", true);
        fallbackResponse.put("retriesExhausted", true);
        fallbackResponse.put("reason", e.getClass().getSimpleName());

        return fallbackResponse;
    }
}
