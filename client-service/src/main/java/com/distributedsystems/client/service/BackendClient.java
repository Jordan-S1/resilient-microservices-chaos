package com.distributedsystems.client.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Service
public class BackendClient {

    private static final Logger logger = LoggerFactory.getLogger(BackendClient.class);

    private final RestTemplate restTemplate;
    private final String backendUrl;

    public BackendClient(RestTemplate restTemplate,
                         @Value("${backend.url:http://backend-service:8080}") String backendUrl) {
        this.restTemplate = restTemplate;
        this.backendUrl = backendUrl;
    }

    /**
     * Calls the backend service to retrieve data
     * This is the basic implementation without any resilience patterns
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> fetchData() {
        String url = backendUrl + "/api/data";
        logger.info("Calling backend service at: {}", url);

        try {
            long startTime = System.currentTimeMillis();
            Map<String, Object> response = restTemplate.getForObject(url, Map.class);
            long duration = System.currentTimeMillis() - startTime;

            logger.info("Backend call successful. Duration: {}ms", duration);
            return response;

        } catch (HttpServerErrorException e) {
            logger.error("Backend returned error: {} - {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new RuntimeException("Backend service error: " + e.getStatusCode(), e);

        } catch (ResourceAccessException e) {
            logger.error("Failed to reach backend service: {}", e.getMessage());
            throw new RuntimeException("Backend service unavailable", e);

        } catch (Exception e) {
            logger.error("Unexpected error calling backend: {}", e.getMessage(), e);
            throw new RuntimeException("Unexpected error", e);
        }
    }

    /**
     * Checks if the backend service is healthy
     */
    @SuppressWarnings("unchecked")
    public boolean isBackendHealthy() {
        String url = backendUrl + "/api/health";
        try {
            Map<String, String> response = restTemplate.getForObject(url, Map.class);
            return response != null && "healthy".equals(response.get("status"));
        } catch (Exception e) {
            logger.warn("Backend health check failed: {}", e.getMessage());
            return false;
        }
    }
}
