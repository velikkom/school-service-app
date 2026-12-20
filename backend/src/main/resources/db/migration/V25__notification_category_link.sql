-- Sprint 8 (2026-12-20, docs/API.md §28, docs/DATABASE_DESIGN.md V25): bildirim kategorisi ve uygulama içi bağlantı.
-- Eski kayıtlar 'OTHER' olur. Okunmamış sayımı / "tümünü okundu say" için (alıcı, okundu) indeksi.
ALTER TABLE notification
    ADD COLUMN category VARCHAR(30) NOT NULL DEFAULT 'OTHER',
    ADD COLUMN link     VARCHAR(300) NULL;

ALTER TABLE notification
    ADD CONSTRAINT chk_notification_category CHECK (category IN ('TRIP_STATUS', 'APPROACH', 'ATTENDANCE',
        'OPERATIONS', 'REQUESTS', 'ANNOUNCEMENT', 'REMINDER', 'OTHER'));

CREATE INDEX idx_notification_recipient_read ON notification (recipient_user_id, is_read);
