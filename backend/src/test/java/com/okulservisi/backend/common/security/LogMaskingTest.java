package com.okulservisi.backend.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.logging.LogMasking;
import org.junit.jupiter.api.Test;

/** Güvenlik denetimi D-6: PostgreSQL ayrıntılarındaki T.C. no ve e-posta loga düşmez. */
class LogMaskingTest {

    @Test
    void sanitizeRemovesPostgresDetailValuesEmailsAndLongDigitRuns() {
        String pg = "ERROR: duplicate key value violates unique constraint \"uq_parent_tc_no\" "
                + "Detail: Key (tc_no)=(10000000146) already exists. user=veli.test@example.test";
        String out = LogMasking.sanitize(pg);
        assertThat(out).doesNotContain("10000000146").doesNotContain("veli.test@example.test");
        assertThat(out).contains("uq_parent_tc_no");
    }

    @Test
    void maskEmailKeepsOnlyFirstCharacters() {
        String masked = LogMasking.maskEmail("veli.test@example.test");
        assertThat(masked).doesNotContain("veli.test").doesNotContain("example.test").startsWith("v");
    }
}
