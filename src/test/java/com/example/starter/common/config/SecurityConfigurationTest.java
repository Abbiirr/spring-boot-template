package com.example.starter.common.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SecurityConfigurationTest {
    @Test
    void scopesCannotBeEnabledWithoutAuthentication() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SecurityConfiguration().api(null, null, false, true, "", "", ""))
                .withMessageContaining("AUTH_SCOPES_ENABLED requires AUTH_ENABLED");
    }
}
