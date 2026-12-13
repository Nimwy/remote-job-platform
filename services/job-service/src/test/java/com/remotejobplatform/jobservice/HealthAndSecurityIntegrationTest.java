package com.remotejobplatform.jobservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class HealthAndSecurityIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthChecksDatabase() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.service").value("job-service"));
    }

    @Test
    void exposesPrometheusMetrics() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("jvm_memory_used_bytes")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("application=\"job-service\"")));
    }

    @Test
    void addsSecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/jobs"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Permissions-Policy", "camera=(), microphone=(), geolocation=()"));
    }

    @Test
    void blocksUnsafeRequestFromUnknownOrigin() throws Exception {
        mockMvc.perform(post("/api/hr/jobs")
                        .header("Origin", "https://evil.example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("security.csrf_origin_blocked"));
    }

    @Test
    void allowsUnsafeRequestFromAllowedOrigin() throws Exception {
        // Không có token nên 401, nhưng quan trọng là không bị 403 CSRF.
        mockMvc.perform(post("/api/hr/jobs")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"T","category_id":1,"job_type":"fulltime",
                                 "description":"d","requirements":"r","location":"VN"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void allowsRequestWithoutOriginHeader() throws Exception {
        mockMvc.perform(post("/api/hr/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"T","category_id":1,"job_type":"fulltime",
                                 "description":"d","requirements":"r","location":"VN"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void allowsSameOriginReferer() throws Exception {
        mockMvc.perform(post("/api/hr/jobs")
                        .header("Referer", "http://localhost:3100/en/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"T","category_id":1,"job_type":"fulltime",
                                 "description":"d","requirements":"r","location":"VN"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns405ForWrongMethod() throws Exception {
        mockMvc.perform(post("/api/jobs/1"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error.code").value("http_405"));
    }

    @Test
    void returns415ForUnsupportedMediaType() throws Exception {
        mockMvc.perform(post("/api/hr/jobs")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("http_415"));
    }

    @Test
    void returns404ForUnknownRoute() throws Exception {
        mockMvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("http_404"));
    }
}
