package com.remotejobplatform.authservice.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.dto.HrProfileDtos.HrProfileResponse;
import com.remotejobplatform.authservice.dto.HrProfileDtos.HrProfileUpdateRequest;
import com.remotejobplatform.authservice.security.CurrentUserService;
import com.remotejobplatform.authservice.service.HrProfileService;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/hr")
public class HrProfileController {

    private final HrProfileService hrProfileService;
    private final CurrentUserService currentUserService;

    public HrProfileController(HrProfileService hrProfileService,
                               CurrentUserService currentUserService) {
        this.hrProfileService = hrProfileService;
        this.currentUserService = currentUserService;
    }

    @GetMapping("/profile")
    public HrProfileResponse getProfile(HttpServletRequest request) {
        return hrProfileService.getProfile(currentUserService.requireActiveHr(request).getId());
    }

    @PatchMapping("/profile")
    public HrProfileResponse updateProfile(@RequestBody HrProfileUpdateRequest payload,
                                           HttpServletRequest request) {
        return hrProfileService.updateProfile(currentUserService.requireActiveHr(request).getId(), payload);
    }
}
