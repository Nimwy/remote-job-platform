package com.remotejobplatform.jobservice.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.CatalogCategoryResponse;
import com.remotejobplatform.jobservice.dto.CategoryCreateRequest;
import com.remotejobplatform.jobservice.dto.CategoryUpdateRequest;
import com.remotejobplatform.jobservice.dto.TagCreateRequest;
import com.remotejobplatform.jobservice.dto.TagResponse;
import com.remotejobplatform.jobservice.dto.TagUpdateRequest;
import com.remotejobplatform.jobservice.security.CurrentUserResolver;
import com.remotejobplatform.jobservice.service.AdminCatalogService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/admin")
public class AdminCatalogController {

    private final AdminCatalogService adminCatalogService;
    private final CurrentUserResolver currentUserResolver;

    public AdminCatalogController(AdminCatalogService adminCatalogService,
                                  CurrentUserResolver currentUserResolver) {
        this.adminCatalogService = adminCatalogService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping("/categories")
    public List<CatalogCategoryResponse> listCategories(HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminCatalogService.listCategories();
    }

    @PostMapping("/categories")
    public ResponseEntity<CatalogCategoryResponse> createCategory(
            @Valid @RequestBody CategoryCreateRequest payload,
            HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(adminCatalogService.createCategory(payload));
    }

    @PatchMapping("/categories/{categoryId}")
    public CatalogCategoryResponse updateCategory(@PathVariable Long categoryId,
                                                  @Valid @RequestBody CategoryUpdateRequest payload,
                                                  HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminCatalogService.updateCategory(categoryId, payload);
    }

    @PostMapping("/categories/{categoryId}/deactivate")
    public CatalogCategoryResponse deactivateCategory(@PathVariable Long categoryId,
                                                      HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminCatalogService.deactivateCategory(categoryId);
    }

    @GetMapping("/tags")
    public List<TagResponse> listTags(HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminCatalogService.listTags();
    }

    @PostMapping("/tags")
    public ResponseEntity<TagResponse> createTag(@Valid @RequestBody TagCreateRequest payload,
                                                 HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(adminCatalogService.createTag(payload));
    }

    @PatchMapping("/tags/{tagId}")
    public TagResponse updateTag(@PathVariable Long tagId,
                                 @Valid @RequestBody TagUpdateRequest payload,
                                 HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminCatalogService.updateTag(tagId, payload);
    }

    @PostMapping("/tags/{tagId}/deactivate")
    public TagResponse deactivateTag(@PathVariable Long tagId, HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminCatalogService.deactivateTag(tagId);
    }
}
