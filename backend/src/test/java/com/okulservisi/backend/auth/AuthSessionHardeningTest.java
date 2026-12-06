package com.okulservisi.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.dto.request.ChangePasswordRequest;
import com.okulservisi.backend.auth.dto.request.LoginRequest;
import com.okulservisi.backend.auth.dto.request.LogoutRequest;
import com.okulservisi.backend.auth.dto.request.RefreshRequest;
import com.okulservisi.backend.auth.dto.response.LoginResponse;
import com.okulservisi.backend.auth.dto.response.RefreshResponse;
import com.okulservisi.backend.auth.entity.RefreshToken;
import com.okulservisi.backend.auth.repository.RefreshTokenRepository;
import com.okulservisi.backend.auth.security.ClientIpResolver;
import com.okulservisi.backend.auth.security.OpaqueTokenGenerator;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Güvenlik denetimi D-5 (refresh döndürme + yeniden kullanım tespiti, çıkış ve şifre değişikliğinde
 * geçersizleştirme, paralel yenilemede meşru oturumun korunması) ve Y-2 (istemci IP güveni, kilitleme).
 */
class AuthSessionHardeningTest extends AbstractIntegrationTest {

    private static final String INTERNAL_KEY = "test-only-internal-service-key-32bytes";

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private OpaqueTokenGenerator opaqueTokenGenerator;

    private User newUser() {
        return TestUsers.createUser(userRepository, passwordEncoder, Role.PARENT, true);
    }

    private LoginResponse login(User user, String clientIp) {
        HttpHeaders headers = new HttpHeaders();
        if (clientIp != null) {
            headers.set(ClientIpResolver.INTERNAL_KEY_HEADER, INTERNAL_KEY);
            headers.set(ClientIpResolver.CLIENT_IP_HEADER, clientIp);
        }
        ResponseEntity<LoginResponse> response = restTemplate().exchange("/api/auth/login", HttpMethod.POST,
                new HttpEntity<>(new LoginRequest(user.getEmail(), TestUsers.DEFAULT_RAW_PASSWORD, null), headers),
                LoginResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private ResponseEntity<String> refresh(String refreshToken) {
        return restTemplate().postForEntity("/api/auth/refresh", new RefreshRequest(refreshToken), String.class);
    }

    private ResponseEntity<RefreshResponse> refreshTyped(String refreshToken) {
        return restTemplate().postForEntity("/api/auth/refresh", new RefreshRequest(refreshToken), RefreshResponse.class);
    }

    private HttpStatus me(String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        return HttpStatus.valueOf(restTemplate().exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers),
                String.class).getStatusCode().value());
    }

    @Test
    void refreshRotatesTokenAndKeepsSession() {
        LoginResponse session = login(newUser(), null);

        ResponseEntity<RefreshResponse> rotated = refreshTyped(session.refreshToken());

        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rotated.getBody().refreshToken()).isNotBlank().isNotEqualTo(session.refreshToken());
        // PostgreSQL mikro saniye saklar; karşılaştırma milisaniye hassasiyetinde.
        assertThat(rotated.getBody().refreshTokenExpiresAt().truncatedTo(java.time.temporal.ChronoUnit.MILLIS))
                .as("mutlak oturum süresi uzamaz")
                .isEqualTo(session.refreshTokenExpiresAt().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        assertThat(me(rotated.getBody().accessToken())).isEqualTo(HttpStatus.OK);
    }

    @Test
    void parallelRefreshesWithSameToken_doNotKillLegitimateSession() throws Exception {
        LoginResponse session = login(newUser(), null);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<RefreshResponse> results = new ArrayList<>();
        try {
            List<Future<ResponseEntity<RefreshResponse>>> futures = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                futures.add(pool.submit(() -> refreshTyped(session.refreshToken())));
            }
            for (Future<ResponseEntity<RefreshResponse>> f : futures) {
                ResponseEntity<RefreshResponse> r = f.get(30, TimeUnit.SECONDS);
                assertThat(r.getStatusCode()).as("eşzamanlı sekmeler 401 almamalı").isEqualTo(HttpStatus.OK);
                results.add(r.getBody());
            }
        } finally {
            pool.shutdownNow();
        }
        List<String> newRefreshTokens = results.stream().map(RefreshResponse::refreshToken).filter(t -> t != null).toList();
        assertThat(newRefreshTokens).as("tek bir ardıl refresh token üretilir").hasSize(1);
        results.forEach(r -> assertThat(me(r.accessToken())).isEqualTo(HttpStatus.OK));
        assertThat(refresh(newRefreshTokens.get(0)).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void reuseOfRotatedTokenAfterGrace_revokesWholeSession() {
        LoginResponse session = login(newUser(), null);
        RefreshResponse rotated = refreshTyped(session.refreshToken()).getBody();
        // Ödünç alma penceresini geçmiş gibi: eski token'ın döndürülme zamanını geri al.
        RefreshToken old = refreshTokenRepository.findByTokenHash(opaqueTokenGenerator.hash(session.refreshToken())).orElseThrow();
        old.setRotatedAt(Instant.now().minusSeconds(120));
        refreshTokenRepository.save(old);

        assertThat(refresh(session.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(rotated.refreshToken()).getStatusCode())
                .as("çalınmış olabilecek token yeniden kullanılınca ardıl token da geçersiz olur").isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(me(rotated.accessToken())).as("oturuma bağlı access token da düşer").isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void logoutInvalidatesRefreshAndAccessTokenOfThatSessionOnly() {
        User user = newUser();
        LoginResponse phone = login(user, null);
        LoginResponse laptop = login(user, null);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(phone.accessToken());

        ResponseEntity<Void> logout = restTemplate().exchange("/api/auth/logout", HttpMethod.POST,
                new HttpEntity<>(new LogoutRequest(phone.refreshToken()), headers), Void.class);

        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(me(phone.accessToken())).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(phone.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(me(laptop.accessToken())).as("diğer cihaz etkilenmez").isEqualTo(HttpStatus.OK);
    }

    @Test
    void passwordChangeInvalidatesAllSessionsAndOldAccessTokens() {
        User user = newUser();
        LoginResponse a = login(user, null);
        LoginResponse b = login(user, null);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(a.accessToken());

        ResponseEntity<Void> change = restTemplate().exchange("/api/auth/change-password", HttpMethod.POST,
                new HttpEntity<>(new ChangePasswordRequest(TestUsers.DEFAULT_RAW_PASSWORD, "Yeni-Guclu-Sifre-42!"), headers),
                Void.class);

        assertThat(change.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(me(a.accessToken())).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(me(b.accessToken())).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(b.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void forwardedForHeaderFromClientIsIgnored_butProvenClientIpIsolatesLockout() {
        User victim = newUser();
        String spoofedXff = "203.0.113." + (1 + (int) (Math.random() * 200));
        // Saldırgan aynı bağlantıdan (127.0.0.1) farklı X-Forwarded-For yazarak sınırı aşamaz.
        HttpStatus last = null;
        for (int i = 0; i < 6; i++) {
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Forwarded-For", "198.18." + i + ".1");
            headers.set(ClientIpResolver.CLIENT_IP_HEADER, "198.18." + i + ".2"); // anahtarsız: yok sayılır
            last = HttpStatus.valueOf(restTemplate().exchange("/api/auth/login", HttpMethod.POST,
                    new HttpEntity<>(new LoginRequest(victim.getEmail(), "Yanlis-Sifre-" + i, null), headers),
                    ApiError.class).getStatusCode().value());
        }
        assertThat(last).as("6. deneme, sahte başlıklara rağmen aynı istemci sayılır").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Meşru kullanıcı başka bir istemciden (BFF'in kanıtladığı IP) giriş yapabilir.
        LoginResponse ok = login(victim, spoofedXff);
        assertThat(ok.accessToken()).isNotBlank();
    }

    @Test
    void loginForUnknownAccountStillRuns401WithoutLeak() {
        ResponseEntity<ApiError> unknown = restTemplate().postForEntity("/api/auth/login",
                new LoginRequest("yok-" + UUID.randomUUID() + "@ssp-test.local", "Herhangi-Sifre-1!", null), ApiError.class);
        User user = newUser();
        ResponseEntity<ApiError> wrong = restTemplate().postForEntity("/api/auth/login",
                new LoginRequest(user.getEmail(), "Herhangi-Sifre-1!", null), ApiError.class);

        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED).isEqualTo(wrong.getStatusCode());
        assertThat(unknown.getBody().message()).isEqualTo(wrong.getBody().message());
    }
}
