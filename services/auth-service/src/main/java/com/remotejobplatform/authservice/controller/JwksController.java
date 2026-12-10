package com.remotejobplatform.authservice.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.security.JwtService;

@RestController
@RequestMapping("/api/auth")
public class JwksController {

    private final JwtService jwtService;

    public JwksController(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @GetMapping("/jwks")
    public Map<String, Object> jwks() {
        return jwtService.jwks();
    }
}
