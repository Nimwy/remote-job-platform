package com.remotejobplatform.authservice.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Regression: job-service đọc payload bằng snake_case.
 * Nếu đổi tên field mà quên @JsonProperty, e2e sẽ fail với 422 profile_version.
 */
class JobServiceProjectionClientTest {

    @Test
    void payloadSerializesToSnakeCase() {
        JobServiceProjectionClient.ProjectionPayload payload =
                new JobServiceProjectionClient.ProjectionPayload(
                        3L,
                        "Corp",
                        "ACTIVE",
                        List.of(Map.of("channel", "email", "value", "hr@corp.vn")));

        String json = JsonMapper.builder().build().writeValueAsString(payload);

        assertThat(json)
                .contains("\"profile_version\":3")
                .contains("\"company_name\":\"Corp\"")
                .contains("\"account_status\":\"ACTIVE\"")
                .contains("\"contacts\"")
                .doesNotContain("profileVersion")
                .doesNotContain("companyName")
                .doesNotContain("accountStatus");
    }
}
