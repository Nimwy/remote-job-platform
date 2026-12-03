package com.remotejobplatform.jobservice.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.CatalogCategoryResponse;
import com.remotejobplatform.jobservice.dto.TagResponse;
import com.remotejobplatform.jobservice.service.CatalogQueryService;

@RestController
@RequestMapping("/api")
public class CatalogController {

    private final CatalogQueryService catalogQueryService;

    public CatalogController(CatalogQueryService catalogQueryService) {
        this.catalogQueryService = catalogQueryService;
    }

    @GetMapping("/categories")
    public List<CatalogCategoryResponse> listCategories() {
        return catalogQueryService.listCategories();
    }

    @GetMapping("/tags")
    public List<TagResponse> listTags() {
        return catalogQueryService.listTags();
    }
}
