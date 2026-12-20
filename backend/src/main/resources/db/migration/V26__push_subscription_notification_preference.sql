-- Sprint 9 (2026-12-20, docs/API.md §29, docs/DATABASE_DESIGN.md V26): Web Push abonelikleri ve kullanıcı
-- bazlı anlık bildirim tercihleri. Tercih kaydı yoksa kategori AÇIK sayılır; OPERATIONS her zaman açıktır
-- (uygulama katmanında zorlanır).
CREATE TABLE push_subscription (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    endpoint        TEXT         NOT NULL,
    p256dh          VARCHAR(200) NOT NULL,
    auth            VARCHAR(100) NOT NULL,
    user_agent      VARCHAR(300) NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_success_at TIMESTAMPTZ  NULL,
    failure_count   INT          NOT NULL DEFAULT 0,
    CONSTRAINT uq_push_subscription_endpoint UNIQUE (endpoint)
);

CREATE INDEX idx_push_subscription_user ON push_subscription (user_id);

CREATE TABLE notification_preference (
    user_id      BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    category     VARCHAR(30) NOT NULL,
    push_enabled BOOLEAN     NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, category),
    CONSTRAINT chk_notification_preference_category CHECK (category IN ('TRIP_STATUS', 'APPROACH', 'ATTENDANCE',
        'OPERATIONS', 'REQUESTS', 'ANNOUNCEMENT', 'REMINDER', 'OTHER'))
);
