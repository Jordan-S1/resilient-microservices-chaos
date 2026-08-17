package com.distributedsystems.backend.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Random;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class BackendController {
    private static final Logger logger = LoggerFactory.getLogger(BackendController.class);
    private final Random random = new Random();

    private double failureRate = 0.0; // 0.0 to 1.0 (0% to 100%)
    private int delayMs = 0; // Delay in milliseconds

    /**
     * Healthcheck endpoint - always returns 200 OK
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "healthy");
        return ResponseEntity.ok(response);
    }

    /**
     * Main endpoint that can simulate failures and delays
     */
    @GetMapping("/data")
    public ResponseEntity<Map<String, Object>> process() throws InterruptedException {
        logger.info("Received request to /api/data");
        try {
            // Simulate delay if configured
            if (delayMs > 0) {
                logger.info("Simulating delay of {}ms", delayMs);
                Thread.sleep(delayMs);
            }

            // Simulate failure if configured
            if (failureRate > 0 && random.nextDouble() < failureRate) {
                logger.warn("Simulating failure (failure rate: {})", failureRate);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .body(createErrorResponse("Simulated backend failure"));
            }

            // Return successful response
            Map<String, Object> response = new HashMap<>();
            response.put("message", "Success from BackendService");
            response.put("timestamp", LocalDateTime.now().toString());
            response.put("data", "Sample data payload");
            response.put("requestId", java.util.UUID.randomUUID().toString());

            logger.info("Returning successful response");
            return ResponseEntity.ok(response);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.error("Thread interrupted during delay simulation", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(createErrorResponse("Request interrupted"));
        }
    }

    /**
     * Endpoint to configure failure rate
     */
    @PostMapping("/config/failure-rate")
    public ResponseEntity<Map<String, String>> setFailureRate(@RequestParam double rate) {
        if (rate < 0.0 || rate > 1.0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Rate must be between 0.0 and 1.0"));
        }
        this.failureRate = rate;
        logger.info("Failure rate set to: {}", rate);
        return ResponseEntity.ok(Map.of(
                "message", "Failure rate updated",
                "failureRate", String.valueOf(rate)
        ));
    }

    /**
     * Endpoint to configure delay
     */
    @PostMapping("/config/delay")
    public ResponseEntity<Map<String, String>> setDelay(@RequestParam int delayMs) {
        if (delayMs < 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Delay must be non-negative"));
        }
        this.delayMs = delayMs;
        logger.info("Delay set to: {}ms", delayMs);
        return ResponseEntity.ok(Map.of(
                "message", "Delay updated",
                "delayMs", String.valueOf(delayMs)
        ));
    }

    /**
     * Endpoint to get current configuration
     */
    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> getConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("failureRate", failureRate);
        config.put("delayMs", delayMs);
        return ResponseEntity.ok(config);
    }

/**
 * Helper method to create error response
 */
private Map<String, Object> createErrorResponse(String message) {
    Map<String, Object> error = new HashMap<>();
    error.put("error", message);
    error.put("timestamp", LocalDateTime.now().toString());
    return error;
}
}
