package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;

import com.remotejobplatform.authservice.client.GoogleOAuthClient;
import com.remotejobplatform.authservice.config.GoogleOAuthProperties;
import com.remotejobplatform.authservice.controller.GoogleOAuthController;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.security.OAuthStateService;
import com.remotejobplatform.authservice.service.AuthCookieService;
import com.remotejobplatform.authservice.service.AuthService;
import com.remotejobplatform.authservice.service.GoogleAuthService;

class GoogleOAuthDisabledTest {

    @Test
    void returns501WhenNotConfigured() {
        GoogleOAuthProperties properties = new GoogleOAuthProperties();

        GoogleOAuthController controller = new GoogleOAuthController(
                properties,
                mock(GoogleOAuthClient.class),
                mock(GoogleAuthService.class),
                mock(AuthService.class),
                mock(AuthCookieService.class),
                mock(OAuthStateService.class)
        );

        assertThatThrownBy(() -> controller.login(null))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(501);
                    assertThat(api.getCode()).isEqualTo("auth.google_not_configured");
                });
    }

    @Test
    void configuredOnlyWhenIdAndSecretPresent() {
        GoogleOAuthProperties properties = new GoogleOAuthProperties();
        assertThat(properties.isConfigured()).isFalse();

        properties.setClientId("id");
        assertThat(properties.isConfigured()).isFalse();

        properties.setClientSecret("secret");
        assertThat(properties.isConfigured()).isTrue();
    }
}
