package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import jakarta.servlet.http.Cookie;

class AdminCatalogApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        new JobTestData(jdbcTemplate).clean();
    }

    @Test
    void requiresAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/categories"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/categories").cookie(hrCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.forbidden_admin"));
    }

    @Test
    void listsAllCategoriesIncludingInactive() throws Exception {
        insertCategory("Frontend", "frontend", 1, true);
        insertCategory("Legacy", "legacy", 0, false);

        mockMvc.perform(get("/api/admin/categories").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].slug").value("legacy"))
                .andExpect(jsonPath("$[0].is_active").value(false))
                .andExpect(jsonPath("$[1].slug").value("frontend"));
    }

    @Test
    void createsCategoryWithGeneratedAndExplicitSlug() throws Exception {
        mockMvc.perform(post("/api/admin/categories").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Backend","sort_order":2}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("backend"))
                .andExpect(jsonPath("$.sort_order").value(2))
                .andExpect(jsonPath("$.is_active").value(true));

        mockMvc.perform(post("/api/admin/categories").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Mobile Apps","slug":"mobile"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("mobile"));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM categories", Integer.class);
        assertThat(rows).isEqualTo(2);
    }

    @Test
    void generatesUniqueSlugWhenNameRepeats() throws Exception {
        insertCategory("Frontend", "frontend", 1, true);

        mockMvc.perform(post("/api/admin/categories").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Frontend"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("frontend-2"));
    }

    @Test
    void rejectsDuplicateExplicitSlug() throws Exception {
        insertCategory("Frontend", "frontend", 1, true);

        mockMvc.perform(post("/api/admin/categories").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Other","slug":"frontend"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("catalog.category_slug_exists"));
    }

    @Test
    void updatesAndDeactivatesCategory() throws Exception {
        Long id = insertCategory("Frontend", "frontend", 1, true);

        mockMvc.perform(patch("/api/admin/categories/{id}", id).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Front End","slug":"front-end","sort_order":5}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Front End"))
                .andExpect(jsonPath("$.slug").value("front-end"))
                .andExpect(jsonPath("$.sort_order").value(5));

        mockMvc.perform(post("/api/admin/categories/{id}/deactivate", id).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_active").value(false));

        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/admin/categories").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].is_active").value(false));
    }

    @Test
    void rejectsUnknownCategoryAndDuplicateSlugOnUpdate() throws Exception {
        insertCategory("Frontend", "frontend", 1, true);
        Long other = insertCategory("Backend", "backend", 2, true);

        mockMvc.perform(patch("/api/admin/categories/{id}", 999999).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"X"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("catalog.category_not_found"));

        mockMvc.perform(patch("/api/admin/categories/{id}", other).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug":"frontend"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("catalog.category_slug_exists"));
    }

    @Test
    void managesTagsIncludingDeactivation() throws Exception {
        mockMvc.perform(post("/api/admin/tags").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"React"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("react"))
                .andExpect(jsonPath("$.is_active").value(true));

        Long tagId = jdbcTemplate.queryForObject("SELECT id FROM tags WHERE slug = 'react'", Long.class);

        mockMvc.perform(post("/api/admin/tags").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"React","slug":"react"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("catalog.tag_slug_exists"));

        mockMvc.perform(patch("/api/admin/tags/{id}", tagId).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"React 19"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("React 19"));

        mockMvc.perform(post("/api/admin/tags/{id}/deactivate", tagId).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_active").value(false));

        mockMvc.perform(get("/api/tags"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/admin/tags").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].is_active").value(false));
    }

    @Test
    void rejectsInvalidPayload() throws Exception {
        mockMvc.perform(post("/api/admin/categories").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":""}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));

        mockMvc.perform(post("/api/admin/tags").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s"}
                                """.formatted("x".repeat(60))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void reactivatesThroughPatch() throws Exception {
        Long id = insertCategory("Legacy", "legacy", 0, false);

        mockMvc.perform(patch("/api/admin/categories/{id}", id).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"is_active":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_active").value(true));

        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    private Long insertCategory(String name, String slug, int sortOrder, boolean active) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO categories (name, slug, sort_order, is_active) "
                        + "VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, name, slug, sortOrder, active);
    }

    private Cookie adminCookie() {
        return new Cookie("access_token", accessToken(9001L, "ADMIN"));
    }

    private Cookie hrCookie() {
        return new Cookie("access_token", accessToken(4001L, "HR"));
    }
}
