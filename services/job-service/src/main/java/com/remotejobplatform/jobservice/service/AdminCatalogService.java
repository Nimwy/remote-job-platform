package com.remotejobplatform.jobservice.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.CatalogCategoryResponse;
import com.remotejobplatform.jobservice.dto.CategoryCreateRequest;
import com.remotejobplatform.jobservice.dto.CategoryUpdateRequest;
import com.remotejobplatform.jobservice.dto.TagCreateRequest;
import com.remotejobplatform.jobservice.dto.TagResponse;
import com.remotejobplatform.jobservice.dto.TagUpdateRequest;
import com.remotejobplatform.jobservice.entity.Category;
import com.remotejobplatform.jobservice.entity.Tag;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.repository.CategoryRepository;
import com.remotejobplatform.jobservice.repository.TagRepository;

@Service
public class AdminCatalogService {

    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;
    private final SlugService slugService;

    public AdminCatalogService(CategoryRepository categoryRepository,
                               TagRepository tagRepository,
                               SlugService slugService) {
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
        this.slugService = slugService;
    }

    // --- Categories ---

    @Transactional(readOnly = true)
    public List<CatalogCategoryResponse> listCategories() {
        return categoryRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(this::toCategoryResponse)
                .toList();
    }

    @Transactional
    public CatalogCategoryResponse createCategory(CategoryCreateRequest request) {
        String name = request.name().trim();
        String slug = resolveCategorySlug(request.slug(), name);
        int sortOrder = request.sortOrder() == null ? 0 : request.sortOrder();

        Category category = new Category(name, slug, sortOrder, true);
        return toCategoryResponse(categoryRepository.save(category));
    }

    @Transactional
    public CatalogCategoryResponse updateCategory(Long id, CategoryUpdateRequest request) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ApiException(
                        404, "catalog.category_not_found", "Không tìm thấy category"));

        if (request.name() != null) {
            String name = request.name().trim();
            if (name.isEmpty()) {
                throw new ApiException(422, "validation_error", "name không được rỗng");
            }
            category.setName(name);
        }

        if (request.slug() != null) {
            String slug = request.slug().trim();
            if (slug.isEmpty()) {
                throw new ApiException(422, "validation_error", "slug không được rỗng");
            }
            if (!slug.equals(category.getSlug()) && categoryRepository.existsBySlug(slug)) {
                throw new ApiException(409, "catalog.category_slug_exists", "Slug category đã tồn tại");
            }
            category.setSlug(slug);
        }

        if (request.sortOrder() != null) {
            category.setSortOrder(request.sortOrder());
        }
        if (request.active() != null) {
            category.setActive(request.active());
        }

        return toCategoryResponse(category);
    }

    @Transactional
    public CatalogCategoryResponse deactivateCategory(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ApiException(
                        404, "catalog.category_not_found", "Không tìm thấy category"));
        category.setActive(false);
        return toCategoryResponse(category);
    }

    // --- Tags ---

    @Transactional(readOnly = true)
    public List<TagResponse> listTags() {
        return tagRepository.findAllByOrderByNameAscIdAsc().stream()
                .map(this::toTagResponse)
                .toList();
    }

    @Transactional
    public TagResponse createTag(TagCreateRequest request) {
        String name = request.name().trim();
        String slug = resolveTagSlug(request.slug(), name);

        Tag tag = new Tag(name, slug, true);
        return toTagResponse(tagRepository.save(tag));
    }

    @Transactional
    public TagResponse updateTag(Long id, TagUpdateRequest request) {
        Tag tag = tagRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "catalog.tag_not_found", "Không tìm thấy tag"));

        if (request.name() != null) {
            String name = request.name().trim();
            if (name.isEmpty()) {
                throw new ApiException(422, "validation_error", "name không được rỗng");
            }
            tag.setName(name);
        }

        if (request.slug() != null) {
            String slug = request.slug().trim();
            if (slug.isEmpty()) {
                throw new ApiException(422, "validation_error", "slug không được rỗng");
            }
            if (!slug.equals(tag.getSlug()) && tagRepository.existsBySlug(slug)) {
                throw new ApiException(409, "catalog.tag_slug_exists", "Slug tag đã tồn tại");
            }
            tag.setSlug(slug);
        }

        if (request.active() != null) {
            tag.setActive(request.active());
        }

        return toTagResponse(tag);
    }

    @Transactional
    public TagResponse deactivateTag(Long id) {
        Tag tag = tagRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "catalog.tag_not_found", "Không tìm thấy tag"));
        tag.setActive(false);
        return toTagResponse(tag);
    }

    /**
     * Slug tường minh → giữ nguyên nhưng phải unique (409 nếu trùng).
     * Không truyền slug → sinh từ name, tự thêm hậu tố số khi trùng (parity Python).
     */
    private String resolveCategorySlug(String requestedSlug, String name) {
        if (requestedSlug != null && !requestedSlug.isBlank()) {
            String slug = requestedSlug.trim();
            if (categoryRepository.existsBySlug(slug)) {
                throw new ApiException(409, "catalog.category_slug_exists", "Slug category đã tồn tại");
            }
            return slug;
        }

        Set<String> existing = categoryRepository.findAll().stream()
                .map(Category::getSlug)
                .collect(Collectors.toSet());
        return slugService.uniqueSlug(fallbackBase(name, "muc"), existing);
    }

    private String resolveTagSlug(String requestedSlug, String name) {
        if (requestedSlug != null && !requestedSlug.isBlank()) {
            String slug = requestedSlug.trim();
            if (tagRepository.existsBySlug(slug)) {
                throw new ApiException(409, "catalog.tag_slug_exists", "Slug tag đã tồn tại");
            }
            return slug;
        }

        Set<String> existing = tagRepository.findAll().stream()
                .map(Tag::getSlug)
                .collect(Collectors.toSet());
        return slugService.uniqueSlug(fallbackBase(name, "the"), existing);
    }

    private String fallbackBase(String name, String fallback) {
        String base = slugService.slugify(name);
        return base.isBlank() ? fallback : base;
    }

    private CatalogCategoryResponse toCategoryResponse(Category category) {
        return new CatalogCategoryResponse(
                category.getId(),
                category.getName(),
                category.getSlug(),
                category.getSortOrder(),
                category.isActive()
        );
    }

    private TagResponse toTagResponse(Tag tag) {
        return new TagResponse(
                tag.getId(),
                tag.getName(),
                tag.getSlug(),
                tag.isActive()
        );
    }
}
