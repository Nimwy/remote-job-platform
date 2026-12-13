package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

class RequestIdIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void reusesValidIncomingRequestId() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get("/api/jobs")
                        .header("X-Request-Id", "client-req-123"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertThat(response.getHeader("X-Request-Id")).isEqualTo("client-req-123");
    }

    @Test
    void generatesRequestIdWhenMissingOrInvalid() throws Exception {
        MockHttpServletResponse first = mockMvc.perform(get("/api/jobs"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(first.getHeader("X-Request-Id")).isNotBlank();

        MockHttpServletResponse second = mockMvc.perform(get("/api/jobs")
                        .header("X-Request-Id", "bad value with spaces"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(second.getHeader("X-Request-Id"))
                .isNotBlank()
                .doesNotContain(" ");
    }

    @Test
    void actuatorHealthIsAvailable() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
