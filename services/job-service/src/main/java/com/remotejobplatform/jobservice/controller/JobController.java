package com.remotejobplatform.jobservice.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/jobs")
public class JobController {
    
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
            "service", "job-service",
            "status", "UP"
        );
    }
}