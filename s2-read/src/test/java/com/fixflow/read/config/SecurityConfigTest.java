package com.fixflow.read.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigTest {

    private final SecurityConfig securityConfig = new SecurityConfig();

    @Test
    void jwtDecoderRejectsBlankOrShortSecret() {
        assertThatThrownBy(() -> securityConfig.jwtDecoder(new FixFlowProperties(new FixFlowProperties.Jwt(" "), null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> securityConfig.jwtDecoder(
                new FixFlowProperties(new FixFlowProperties.Jwt("too-short"), null)))
                .isInstanceOf(IllegalStateException.class);
    }
}
