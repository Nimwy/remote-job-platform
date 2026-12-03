package com.remotejobplatform.jobservice.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.CatalogCategoryResponse;
import com.remotejobplatform.jobservice.dto.TagResponse;
import com.remotejobplatform.jobservice.repository.CategoryRepository;
import com.remotejobplatform.jobservice.repository.TagRepository;

@Service
public class CatalogQueryService {

    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;

    public CatalogQueryService(CategoryRepository categoryRepository, TagRepository tagRepository) {
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
    }

    @Transactional(readOnly = true)
    public List<CatalogCategoryResponse> listCategories() {
        return categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc().stream()
                .map(category -> new CatalogCategoryResponse(
                        category.getId(),
                        category.getName(),
                        category.getSlug(),
                        category.getSortOrder(),
                        category.isActive()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TagResponse> listTags() {
        return tagRepository.findAllByActiveTrueOrderByNameAscIdAsc().stream()
                .map(tag -> new TagResponse(
                        tag.getId(),
                        tag.getName(),
                        tag.getSlug(),
                        tag.isActive()
                ))
                .toList();
    }
}
