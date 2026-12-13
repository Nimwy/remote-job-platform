package com.remotejobplatform.authservice.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.Test;

class JwtKeyProviderTest {

    @Test
    void generatesDevelopmentKeyWhenUnset() {
        JwtKeyProvider provider = new JwtKeyProvider("", "dev-1", "development");

        assertThat(provider.keyId()).isEqualTo("dev-1");
        assertThat(provider.key().isPrivate()).isTrue();
        Map<String, Object> jwks = provider.jwks();
        assertThat(jwks).containsKey("keys");
    }

    @Test
    void refusesToStartInProductionWithoutKey() {
        assertThatThrownBy(() -> new JwtKeyProvider("", "prod-1", "production"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_PRIVATE_KEY");
    }

    @Test
    void loadsStableKeyFromBase64Pkcs8() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        String base64 = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());

        JwtKeyProvider provider = new JwtKeyProvider(base64, "prod-1", "production");

        assertThat(provider.keyId()).isEqualTo("prod-1");
        assertThat(provider.key().toRSAPublicKey().getModulus())
                .isEqualTo(((java.security.interfaces.RSAPublicKey) keyPair.getPublic()).getModulus());
    }

    @Test
    void rejectsInvalidKeyMaterial() {
        assertThatThrownBy(() -> new JwtKeyProvider("not-base64!!", "dev-1", "development"))
                .isInstanceOf(IllegalStateException.class);
    }
}
