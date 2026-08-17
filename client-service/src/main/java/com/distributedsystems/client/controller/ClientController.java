package com.distributedsystems.client.controller;

import com.distributedsystems.client.service.BackendClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ClientController {
    private static final Logger logger = LoggerFactory.getLogger(ClientController.class);
    private final BackendClient backendClient;

    public ClientController(BackendClient backendClient){
        this.backendClient = backendClient;
    }

    /**
     * Health check endpoint
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "healthy");
        response.put("service", "ClientService");
        return ResponseEntity.ok(response);
    }

    /**
     * Client endpoint that calls the backend without any resilience patterns
     * This is for the baseline test (Part A)
     */
    @GetMapping("/fetch")
    public ResponseEntity<Map<String, Object>> callBackend() {
        logger.info("Received request to fetch data from backend");

        try {
            Map<String, Object> backendData = backendClient.fetchData();

            // Wrap the backend response with client metadata
            Map<String, Object> response = new HashMap<>();
            response.put("clientService", "ClientService");
            response.put("timestamp", LocalDateTime.now().toString());
            response.put("backendData", backendData);
            response.put("status", "success");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error fetching from backend: {}", e.getMessage());

            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("clientService", "ClientService");
            errorResponse.put("timestamp", LocalDateTime.now().toString());
            errorResponse.put("status", "error");
            errorResponse.put("error", e.getMessage());
            errorResponse.put("message", "Failed to fetch data from backend service");

            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(errorResponse);
        }
    }

    /**
     * Endpoint to check if backend is reachable
     */
    @GetMapping("/backend-health")
    public ResponseEntity<Map<String, Object>> checkBackendHealth() {
        boolean isHealthy = backendClient.isBackendHealthy();

        Map<String, Object> response = new HashMap<>();
        response.put("backendHealthy", isHealthy);
        response.put("timestamp", LocalDateTime.now().toString());

        return ResponseEntity.ok(response);
    }

    /**
     * Endpoint to test multiple calls (useful for baseline testing)
     */
    @GetMapping("/test-multiple")
    public ResponseEntity<Map<String, Object>> testMultipleCalls(
            @RequestParam(defaultValue = "5") int count) {

        logger.info("Testing {} calls to backend", count);

        int successCount = 0;
        int failureCount = 0;
        long totalDuration = 0;

        for (int i = 0; i < count; i++) {
            try {
                long start = System.currentTimeMillis();
                backendClient.fetchData();
                long duration = System.currentTimeMillis() - start;
                totalDuration += duration;
                successCount++;
                logger.info("Call {} succeeded in {}ms", i + 1, duration);
            } catch (Exception e) {
                failureCount++;
                logger.error("Call {} failed: {}", i + 1, e.getMessage());
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("totalCalls", count);
        response.put("successCount", successCount);
        response.put("failureCount", failureCount);
        response.put("averageDuration", successCount > 0 ? totalDuration / successCount : 0);
        response.put("successRate", String.format("%.2f%%", (successCount * 100.0) / count));

        return ResponseEntity.ok(response);
    }
}
