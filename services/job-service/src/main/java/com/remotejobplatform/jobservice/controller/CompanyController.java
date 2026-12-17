package com.remotejobplatform.jobservice.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.CompanyResponse;
import com.remotejobplatform.jobservice.service.CompanyService;

@RestController
@RequestMapping("/api/companies")
public class CompanyController {

    private final CompanyService companyService;

    public CompanyController(CompanyService companyService) {
        this.companyService = companyService;
    }

    @GetMapping
    public List<CompanyResponse> list() {
        return companyService.listCompanies();
    }

    @GetMapping("/{slug}")
    public CompanyResponse get(@PathVariable String slug) {
        return companyService.getCompany(slug);
    }
}
