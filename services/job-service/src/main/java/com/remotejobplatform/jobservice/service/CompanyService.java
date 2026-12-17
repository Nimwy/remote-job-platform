package com.remotejobplatform.jobservice.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.CompanyResponse;
import com.remotejobplatform.jobservice.entity.AccountStatus;
import com.remotejobplatform.jobservice.entity.JobStatus;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.repository.JobRepository;

@Service
public class CompanyService {

    private final JobRepository jobRepository;
    private final SlugService slugService;

    public CompanyService(JobRepository jobRepository, SlugService slugService) {
        this.jobRepository = jobRepository;
        this.slugService = slugService;
    }

    @Transactional(readOnly = true)
    public List<CompanyResponse> listCompanies() {
        Instant now = Instant.now();
        return jobRepository.countPublicJobsByCompany(JobStatus.APPROVED, AccountStatus.ACTIVE, now)
                .stream()
                .map(row -> new CompanyResponse(
                        (String) row[0],
                        slugService.slugify((String) row[0]),
                        ((Number) row[1]).longValue()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public CompanyResponse getCompany(String slug) {
        if (slug == null || slug.isBlank()) {
            throw companyNotFound();
        }
        return listCompanies().stream()
                .filter(company -> company.slug().equals(slug.trim()))
                .findFirst()
                .orElseThrow(CompanyService::companyNotFound);
    }

    @Transactional(readOnly = true)
    public Optional<String> findCompanyNameBySlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return Optional.empty();
        }
        return listCompanies().stream()
                .filter(company -> company.slug().equals(slug.trim()))
                .map(CompanyResponse::name)
                .findFirst();
    }

    private static ApiException companyNotFound() {
        return new ApiException(404, "company.not_found", "Không tìm thấy công ty");
    }
}
