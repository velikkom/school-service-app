package com.okulservisi.backend.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.web.GlobalExceptionHandler;
import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;

/** Güvenlik denetimi D-6: PostgreSQL ayrıntısındaki T.C. no ve e-posta loglara yazılmaz (sentetik değerler). */
@ExtendWith(OutputCaptureExtension.class)
class SensitiveLoggingTest {

    private static final String TC = "10000000146";
    private static final String EMAIL = "gizli.kisi@example.test";

    @Test
    void dataIntegrityLogContainsConstraintButNoValues(CapturedOutput output) {
        String detail = "ERROR: duplicate key value violates unique constraint \"uq_parent_tc_no_hash\" "
                + "Detail: Key (tc_no)=(" + TC + ") already exists. email=" + EMAIL;
        DataIntegrityViolationException ex = new DataIntegrityViolationException("could not execute statement; " + detail,
                new ConstraintViolationException(detail, new SQLException(detail, "23505"), "uq_parent_tc_no_hash"));
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", "/api/parents/7");

        var response = new GlobalExceptionHandler().handleDataIntegrity(ex, request);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(output.getAll()).contains("uq_parent_tc_no_hash").doesNotContain(TC).doesNotContain(EMAIL);
        assertThat(response.getBody().message()).doesNotContain(TC);
    }

    @Test
    void unexpectedErrorLogIsSanitized(CapturedOutput output) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/x");
        new GlobalExceptionHandler().handleGeneric(
                new IllegalStateException("Kayıt bulunamadı: tc=" + TC + " e-posta " + EMAIL), request);
        assertThat(output.getAll()).contains("IllegalStateException").doesNotContain(TC).doesNotContain(EMAIL);
    }
}
