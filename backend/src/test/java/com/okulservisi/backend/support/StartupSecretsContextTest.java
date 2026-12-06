package com.okulservisi.backend.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.okulservisi.backend.BackendApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Güvenlik denetimi K-1 / D-7: güvensiz yapılandırmayla uygulama BAŞLAMAZ; geçerli yapılandırmayla temiz bir
 * kurulum (boş şemaya tüm migration'lar) başlar. Ayrı, geçici bir veritabanı şeması kullanır.
 */
@Tag("integration")
class StartupSecretsContextTest {

    private static String[] baseProperties(String schema) {
        var pg = AbstractIntegrationTest.postgresContainer();
        return new String[] {
            "--spring.datasource.url=" + pg.getJdbcUrl() + "&currentSchema=" + schema,
            "--spring.datasource.username=" + pg.getUsername(),
            "--spring.datasource.password=" + pg.getPassword(),
            "--spring.flyway.schemas=" + schema,
            "--spring.flyway.create-schemas=true",
            "--server.port=0",
            // application.yml varsayılanı prod; test profili onun yerine geçer (eklenmez).
            "--spring.profiles.active=test"
        };
    }

    // Komut satırı argümanları application-test.yml'den önceliklidir (builder.properties() varsayılan özelliktir).
    private static ConfigurableApplicationContext start(String schema, String... overrides) {
        String[] base = baseProperties(schema);
        String[] args = java.util.Arrays.copyOf(base, base.length + overrides.length);
        for (int i = 0; i < overrides.length; i++) {
            args[base.length + i] = "--" + overrides[i];
        }
        return new SpringApplicationBuilder(BackendApplication.class)
                .web(WebApplicationType.NONE)
                .run(args);
    }

    private static String rootMessages(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            sb.append(c.getMessage()).append('\n');
        }
        return sb.toString();
    }

    @Test
    void placeholderJwtSecretPreventsStartup() {
        String placeholder = "replace_with_base64_encoded_secret_min_32_bytes";
        assertThatThrownBy(() -> start("startup_jwt", "app.jwt.secret=" + placeholder))
                .satisfies(ex -> assertThat(rootMessages(ex)).contains("JWT_SECRET").doesNotContain(placeholder));
    }

    @Test
    void missingDataEncryptionKeyPreventsStartup() {
        assertThatThrownBy(() -> start("startup_dek", "app.security.data-encryption-key="))
                .satisfies(ex -> assertThat(rootMessages(ex)).contains("DATA_ENCRYPTION_KEY"));
    }

    @Test
    void weakInternalServiceKeyPreventsStartup() {
        assertThatThrownBy(() -> start("startup_isk", "app.security.internal-service-key=change-me"))
                .satisfies(ex -> assertThat(rootMessages(ex)).contains("INTERNAL_SERVICE_KEY").doesNotContain("=change-me"));
    }

    @Test
    void validConfigurationStartsOnCleanSchema() {
        try (ConfigurableApplicationContext ctx = start("startup_clean")) {
            assertThat(ctx.isRunning()).isTrue();
        }
    }
}
