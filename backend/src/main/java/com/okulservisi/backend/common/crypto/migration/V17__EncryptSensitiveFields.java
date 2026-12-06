package com.okulservisi.backend.common.crypto.migration;

import com.okulservisi.backend.common.crypto.SensitiveDataCipher;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

/**
 * Güvenlik denetimi D-7 veri geçişi: mevcut düz metin {@code student.tc_no}, {@code student.health_note} ve
 * {@code parent.tc_no} değerlerini {@code DATA_ENCRYPTION_KEY} ile şifreler ve {@code tc_no_hash} kör
 * indeksini doldurur. İdempotenttir: zaten {@code enc:v1:} önekli değerlere dokunmaz. Değerler hiçbir
 * zaman loglanmaz. Spring Boot, {@code JavaMigration} bean'lerini Flyway'e otomatik ekler.
 */
@Component
public class V17__EncryptSensitiveFields extends BaseJavaMigration {

    private final SensitiveDataCipher cipher;

    public V17__EncryptSensitiveFields(SensitiveDataCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        migrateTable(connection, "student", true);
        migrateTable(connection, "parent", false);
    }

    private void migrateTable(Connection connection, String table, boolean hasHealthNote) throws Exception {
        String select = "select id, tc_no" + (hasHealthNote ? ", health_note" : "") + " from " + table
                + " where (tc_no is not null and tc_no not like 'enc:v1:%')"
                + (hasHealthNote ? " or (health_note is not null and health_note not like 'enc:v1:%')" : "");
        List<Object[]> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(select); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new Object[] {rs.getLong(1), rs.getString(2), hasHealthNote ? rs.getString(3) : null});
            }
        }
        String update = "update " + table + " set tc_no = ?, tc_no_hash = ?" + (hasHealthNote ? ", health_note = ?" : "")
                + " where id = ?";
        try (PreparedStatement ps = connection.prepareStatement(update)) {
            for (Object[] row : rows) {
                String tc = (String) row[1];
                String plainTc = SensitiveDataCipher.isEncrypted(tc) ? cipher.decrypt(tc) : tc;
                ps.setString(1, cipher.encrypt(plainTc));
                ps.setString(2, cipher.blindIndex(plainTc));
                int i = 3;
                if (hasHealthNote) {
                    String note = (String) row[2];
                    ps.setString(i++, note == null || note.isEmpty() ? note : cipher.encrypt(note));
                }
                ps.setLong(i, (Long) row[0]);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
