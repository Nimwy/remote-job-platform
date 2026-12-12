package com.remotejobplatform.jobservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

class JobQueryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void listReturnsOnlyPublicJobsInNewestFirstOrder() throws Exception {
        mockMvc.perform(get("/api/jobs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(20))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.total_pages").value(1))
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].title").value("React Developer"))
                .andExpect(jsonPath("$.items[1].title").value("Java Developer"))
                .andExpect(jsonPath("$.items[2].title").value("Old React Job"));
    }

    @Test
    void listReturnsExpectedItemShape() throws Exception {
        mockMvc.perform(get("/api/jobs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].company_name").value("Corp"))
                .andExpect(jsonPath("$.items[0].category.slug").value("frontend"))
                .andExpect(jsonPath("$.items[0].job_type").value("fulltime"))
                .andExpect(jsonPath("$.items[0].salary_min").value(1000.00))
                .andExpect(jsonPath("$.items[0].salary_max").value(2000.00))
                .andExpect(jsonPath("$.items[0].currency").value("USD"))
                .andExpect(jsonPath("$.items[0].tags[0]").value("React"))
                .andExpect(jsonPath("$.items[0].tag_slugs[0]").value("react"));
    }

    @Test
    void filtersByKeyword() throws Exception {
        mockMvc.perform(get("/api/jobs").param("q", "React"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void filtersByCategory() throws Exception {
        mockMvc.perform(get("/api/jobs").param("category", "frontend"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void filtersByTags() throws Exception {
        mockMvc.perform(get("/api/jobs").param("tags", "react"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].title").value("React Developer"));
    }

    @Test
    void filtersByJobType() throws Exception {
        mockMvc.perform(get("/api/jobs").param("job_type", "fulltime"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void filtersBySalaryRange() throws Exception {
        mockMvc.perform(get("/api/jobs").param("salary_min", "1500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/jobs").param("salary_max", "1500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void filtersByLocationAndTimezone() throws Exception {
        mockMvc.perform(get("/api/jobs").param("location", "vietnam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/jobs").param("timezone", "UTC+7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void paginates() throws Exception {
        mockMvc.perform(get("/api/jobs").param("page", "1").param("page_size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(2))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.items.length()").value(2));

        mockMvc.perform(get("/api/jobs").param("page", "2").param("page_size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void unknownJobTypeReturnsEmptyResult() throws Exception {
        mockMvc.perform(get("/api/jobs").param("job_type", "unknown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void rejectsInvalidPagination() throws Exception {
        mockMvc.perform(get("/api/jobs").param("page", "0"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));

        mockMvc.perform(get("/api/jobs").param("page_size", "101"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void rejectsInvalidNumericParam() throws Exception {
        mockMvc.perform(get("/api/jobs").param("salary_min", "abc"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }
}
