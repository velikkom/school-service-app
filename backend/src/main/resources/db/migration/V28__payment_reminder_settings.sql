-- Sprint 12 (2026-12-23, docs/API.md §32, docs/DATABASE_DESIGN.md V28): ödeme hatırlatmaları.
-- Son ödeme günü (her dönemin YYYY-MM-<gün>'ü); NULL → otomatik hatırlatmalar kapalı, gecikme hesaplanmaz.
-- 28 ile sınırlı: her ayda var olan gün.
ALTER TABLE institution_settings
    ADD COLUMN payment_due_day SMALLINT NULL,
    ADD CONSTRAINT chk_institution_settings_payment_due_day
        CHECK (payment_due_day IS NULL OR payment_due_day BETWEEN 1 AND 28);

-- Son ödeme gününden kaç gün önce "yaklaşan" hatırlatma gider.
ALTER TABLE institution_settings
    ADD COLUMN reminder_days_before SMALLINT NOT NULL DEFAULT 3,
    ADD CONSTRAINT chk_institution_settings_reminder_days_before
        CHECK (reminder_days_before BETWEEN 0 AND 10);

-- Hatırlatma tekrarı notification.event_key ile önlenir (yeni tablo yok). Borçlu listesindeki "son hatırlatma"
-- (lastReminderAt) için ödeme hatırlatması anahtarlarını (pay-due:/pay-late:/pay-manual:<studentId>:...) öğrenci
-- kimliğine göre bulan kısmi ifade indeksi; diğer bildirimler indekse girmez.
CREATE INDEX idx_notification_payment_reminder_student
    ON notification (split_part(event_key, ':', 2), created_at)
    WHERE event_key LIKE 'pay-due:%' OR event_key LIKE 'pay-late:%' OR event_key LIKE 'pay-manual:%';
