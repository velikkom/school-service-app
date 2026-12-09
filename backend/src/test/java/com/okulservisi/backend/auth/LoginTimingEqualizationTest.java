package com.okulservisi.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.okulservisi.backend.auth.dto.request.LoginRequest;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Güvenlik denetimi D-4: olmayan hesap için de aynı BCrypt doğrulama işi yapılır. Tek bir süre ölçümüne
 * dayanmaz; yapılan işin kendisi (matches çağrısı) doğrulanır.
 */
class LoginTimingEqualizationTest extends AbstractIntegrationTest {

    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    @Test
    void unknownAccountRunsOneBcryptVerification() {
        clearInvocations(passwordEncoder);
        var response = restTemplate().postForEntity("/api/auth/login",
                new LoginRequest("yok-" + UUID.randomUUID() + "@ssp-test.local", "Herhangi-Sifre-1!", null), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(passwordEncoder, times(1)).matches(anyString(), anyString());
    }
}
