package com.okulservisi.backend.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.okulservisi.backend.common.crypto.SensitiveDataCipher;
import com.okulservisi.backend.common.crypto.migration.V17__EncryptSensitiveFields;
import java.security.SecureRandom;
import java.sql.Connection;
import java.util.Base64;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Güvenlik migration'larının (V15–V18) MEVCUT bir şema üzerinde doğrulanması: V14 durumundaki sentetik
 * verilere yükseltme uygulanır. Temiz şema doğrulaması tüm test paketinin boş veritabanında başlaması ve
 * {@link StartupSecretsContextTest#validConfigurationStartsOnCleanSchema} ile yapılır.
 */
@Tag("integration")
class SecurityMigrationUpgradeTest {

    private static final String SCHEMA = "upgrade_from_v14";
    private static final String STUDENT_TC = "10000000146";
    private static final String PARENT_TC = "10000000078";
    private static final String HEALTH_NOTE = "Sentetik sağlık notu";

    private static SensitiveDataCipher cipher;
    private static JdbcTemplate jdbc;
    private static DriverManagerDataSource dataSource;

    @BeforeAll
    static void upgradeFromV14() throws Exception {
        var pg = AbstractIntegrationTest.postgresContainer();
        dataSource = new DriverManagerDataSource(pg.getJdbcUrl() + "&currentSchema=" + SCHEMA, pg.getUsername(), pg.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        cipher = new SensitiveDataCipher(Base64.getEncoder().encodeToString(key));

        Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                .locations("classpath:db/migration").target("14").load().migrate();
        seedV14Data();
        Flyway.configure().dataSource(dataSource).schemas(SCHEMA)
                .locations("classpath:db/migration").javaMigrations(new V17__EncryptSensitiveFields(cipher))
                .load().migrate();
    }

    private static void seedV14Data() {
        jdbc.update("insert into app_user (email, password_hash, full_name, role) values ('veli@upgrade.test', 'x', 'Veli Sentetik', 'PARENT')");
        Long userId = jdbc.queryForObject("select id from app_user where email = 'veli@upgrade.test'", Long.class);
        jdbc.update("insert into student (full_name, birth_date, tc_no, health_note) values ('Öğrenci Sentetik', date '2015-01-01', ?, ?)",
                STUDENT_TC, HEALTH_NOTE);
        jdbc.update("insert into parent (user_id, full_name, tc_no) values (?, 'Veli Sentetik', ?)", userId, PARENT_TC);
        jdbc.update("insert into refresh_token (user_id, token_hash, expires_at) values (?, 'hash-1', now() + interval '1 day')", userId);
        for (String status : new String[] {"PENDING_EMAIL_VERIFICATION", "PENDING_EMAIL_VERIFICATION", "EMAIL_VERIFIED"}) {
            String email = status.equals("EMAIL_VERIFIED") ? "dogrulanmis@upgrade.test" : "cift@upgrade.test";
            jdbc.update("insert into registration_request (first_name, last_name, email, password_hash, status) values ('A', 'B', ?, 'eski-hash', ?)",
                    email, status);
        }
    }

    @Test
    void sensitiveFieldsAreEncryptedWithBlindIndex() {
        Map<String, Object> student = jdbc.queryForMap("select tc_no, tc_no_hash, health_note, tc_conflict from student");
        assertThat((String) student.get("tc_no")).startsWith("enc:v1:").doesNotContain(STUDENT_TC);
        assertThat(cipher.decrypt((String) student.get("tc_no"))).isEqualTo(STUDENT_TC);
        assertThat(student.get("tc_no_hash")).isEqualTo(cipher.blindIndex(STUDENT_TC));
        assertThat(cipher.decrypt((String) student.get("health_note"))).isEqualTo(HEALTH_NOTE);
        assertThat(student.get("tc_conflict")).isEqualTo(false);

        Map<String, Object> parent = jdbc.queryForMap("select tc_no, tc_no_hash from parent");
        assertThat((String) parent.get("tc_no")).startsWith("enc:v1:");
        assertThat(parent.get("tc_no_hash")).isEqualTo(cipher.blindIndex(PARENT_TC));
        assertThat(jdbc.queryForObject("select count(*) from student where tc_no like '%" + STUDENT_TC + "%'", Long.class)).isZero();
    }

    @Test
    void blindIndexEnforcesUniqueness() {
        assertThat(jdbc.queryForObject("select count(*) from pg_indexes where schemaname = ? and indexname in "
                + "('uq_student_tc_no_hash', 'uq_parent_tc_no_hash')", Long.class, SCHEMA)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from pg_indexes where schemaname = ? and indexname in "
                + "('uq_student_tc_no', 'uq_parent_tc_no')", Long.class, SCHEMA)).isZero();
    }

    @Test
    void javaMigrationIsIdempotent() throws Exception {
        String before = jdbc.queryForObject("select tc_no from student", String.class);
        try (Connection connection = dataSource.getConnection()) {
            Context context = mock(Context.class);
            when(context.getConnection()).thenReturn(connection);
            new V17__EncryptSensitiveFields(cipher).migrate(context);
        }
        assertThat(jdbc.queryForObject("select tc_no from student", String.class)).isEqualTo(before);
    }

    @Test
    void registrationRequestsAreSafelyMigrated() {
        assertThat(jdbc.queryForObject("select count(*) from registration_request where password_hash is not null "
                + "and status in ('PENDING_EMAIL_VERIFICATION', 'EMAIL_VERIFIED')", Long.class))
                .as("doğrulanmamış talepte saklanan (üzerine yazılabilmiş) şifre geçerli sayılmaz").isZero();
        assertThat(jdbc.queryForList("select status from registration_request where email = 'cift@upgrade.test' order by id", String.class))
                .as("aynı e-postanın eski açık talebi kapatılır").containsExactly("REJECTED", "PENDING_EMAIL_VERIFICATION");
        assertThat(jdbc.queryForObject("select status from registration_request where email = 'dogrulanmis@upgrade.test'", String.class))
                .isEqualTo("EMAIL_VERIFIED");
    }

    @Test
    void sessionAndAuditColumnsAreAdded() {
        assertThat(jdbc.queryForObject("select count(*) from refresh_token where family_id is null", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select token_version from app_user", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from information_schema.columns where table_schema = ? "
                + "and table_name = 'payment' and column_name = 'cancelled_by_user_id'", Long.class, SCHEMA)).isEqualTo(1);
        // V15–V18 uygulanmış olmalı; sonraki migration'lar (V19+) bu testi kırmasın diye en son sürüm değil V18 aranır.
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success and version = '18'", Integer.class)).isOne();
    }
}
