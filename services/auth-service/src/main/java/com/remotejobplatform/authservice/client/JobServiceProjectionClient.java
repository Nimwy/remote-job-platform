package com.remotejobplatform.authservice.client;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonProperty;

@Component
public class JobServiceProjectionClient {

    private static final Logger log = LoggerFactory.getLogger(JobServiceProjectionClient.class);

    private final RestClient restClient;
    private final String internalToken;

    public JobServiceProjectionClient(
            @Value("${app.job-service.base-url:http://localhost:8080}") String baseUrl,
            @Value("${app.internal-token:}") String internalToken,
            @Value("${app.job-service.timeout-ms:3000}") int timeoutMs) {

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
        this.internalToken = internalToken;
    }

    public boolean isConfigured() {
        return !internalToken.isBlank();
    }

    public boolean syncProfile(long hrUserId,
                               long profileVersion,
                               String companyName,
                               String accountStatus,
                               List<Map<String, String>> contacts) {
        if (!isConfigured()) {
            log.warn("Projection sync skipped: app.internal-token is empty");
            return false;
        }

        try {
            restClient.put()
                    .uri("/internal/hr-profiles/{hrUserId}", hrUserId)
                    .header("X-Internal-Token", internalToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ProjectionPayload(profileVersion, companyName, accountStatus, contacts))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientResponseException ex) {
            log.warn("Projection sync rejected for hr_user_id={} status={} body={}",
                    hrUserId, ex.getStatusCode().value(), ex.getResponseBodyAsString());
            return false;
        } catch (RuntimeException ex) {
            log.warn("Projection sync unreachable for hr_user_id={}: {}", hrUserId, ex.getMessage());
            return false;
        }
    }

    /**
     * Lấy số job theo HR từ Job Service. Trả về null khi không gọi được
     * để caller hiển thị "không xác định" thay vì báo sai số 0.
     */
    public Map<Long, Long> fetchJobCounts(List<Long> hrUserIds) {
        if (!isConfigured()) {
            log.warn("Job counts skipped: app.internal-token is empty");
            return null;
        }
        if (hrUserIds == null || hrUserIds.isEmpty()) {
            return Map.of();
        }

        try {
            JobCountsResponse response = restClient.post()
                    .uri("/internal/hr-profiles/job-counts")
                    .header("X-Internal-Token", internalToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new JobCountsPayload(hrUserIds))
                    .retrieve()
                    .body(JobCountsResponse.class);
            return response == null || response.counts() == null ? Map.of() : response.counts();
        } catch (RestClientResponseException ex) {
            log.warn("Job counts rejected status={} body={}",
                    ex.getStatusCode().value(), ex.getResponseBodyAsString());
            return null;
        } catch (RuntimeException ex) {
            log.warn("Job counts unreachable: {}", ex.getMessage());
            return null;
        }
    }

    public record JobCountsPayload(
            @JsonProperty("hr_user_ids") List<Long> hrUserIds
    ) {
    }

    public record JobCountsResponse(
            Map<Long, Long> counts
    ) {
    }

    public record ProjectionPayload(
            @JsonProperty("profile_version") long profileVersion,
            @JsonProperty("company_name") String companyName,
            @JsonProperty("account_status") String accountStatus,
            List<Map<String, String>> contacts
    ) {
    }
}
