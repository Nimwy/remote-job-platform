package com.remotejobplatform.authservice.client;

import java.time.Duration;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.remotejobplatform.authservice.config.GoogleOAuthProperties;
import com.remotejobplatform.authservice.dto.GoogleUserInfo;
import com.remotejobplatform.authservice.exception.ApiException;

@Component
public class GoogleOAuthClient {

    private static final Logger log = LoggerFactory.getLogger(GoogleOAuthClient.class);

    private final GoogleOAuthProperties properties;
    private final RestClient restClient;

    public GoogleOAuthClient(GoogleOAuthProperties properties,
                             @org.springframework.beans.factory.annotation.Value(
                                     "${app.oauth.google.timeout-ms:5000}") int timeoutMs) {
        this.properties = properties;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));

        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public String authorizationUrl(String state) {
        return UriComponentsBuilder.fromUriString(properties.getAuthUri())
                .queryParam("client_id", properties.getClientId())
                .queryParam("redirect_uri", properties.getRedirectUri())
                .queryParam("response_type", "code")
                .queryParam("scope", properties.getScope())
                .queryParam("state", state)
                .queryParam("access_type", "online")
                .build()
                .encode()
                .toUriString();
    }

    public String exchangeCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("code", code);
        form.add("client_id", properties.getClientId());
        form.add("client_secret", properties.getClientSecret());
        form.add("redirect_uri", properties.getRedirectUri());
        form.add("grant_type", "authorization_code");

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = restClient.post()
                    .uri(properties.getTokenUri())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);

            Object accessToken = body == null ? null : body.get("access_token");
            if (accessToken == null || String.valueOf(accessToken).isBlank()) {
                throw new ApiException(400, "auth.google_callback_failed", "Đăng nhập Google thất bại");
            }
            return String.valueOf(accessToken);
        } catch (RestClientResponseException ex) {
            log.warn("Google token exchange failed: status={} body={}",
                    ex.getStatusCode().value(), ex.getResponseBodyAsString());
            throw new ApiException(400, "auth.google_callback_failed", "Đăng nhập Google thất bại");
        } catch (RuntimeException ex) {
            log.warn("Google token exchange unreachable: {}", ex.getMessage());
            throw new ApiException(400, "auth.google_callback_failed", "Đăng nhập Google thất bại");
        }
    }

    public GoogleUserInfo fetchUserInfo(String accessToken) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = restClient.get()
                    .uri(properties.getUserinfoUri())
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(Map.class);

            if (body == null) {
                throw new ApiException(400, "auth.google_missing_info", "Không lấy được thông tin Google");
            }

            String subject = asString(body.get("sub"));
            String email = asString(body.get("email"));
            String name = asString(body.get("name"));

            if (subject == null || email == null || email.isBlank()) {
                throw new ApiException(400, "auth.google_missing_identity", "Thiếu thông tin Google identity");
            }

            return new GoogleUserInfo(subject, email, name);
        } catch (RestClientResponseException ex) {
            log.warn("Google userinfo failed: status={}", ex.getStatusCode().value());
            throw new ApiException(400, "auth.google_callback_failed", "Đăng nhập Google thất bại");
        } catch (RuntimeException ex) {
            if (ex instanceof ApiException apiException) {
                throw apiException;
            }
            log.warn("Google userinfo unreachable: {}", ex.getMessage());
            throw new ApiException(400, "auth.google_callback_failed", "Đăng nhập Google thất bại");
        }
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
