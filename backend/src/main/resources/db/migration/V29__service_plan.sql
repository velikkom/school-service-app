-- Sprint 14 (2026-12-23, docs/API.md §33, docs/DATABASE_DESIGN.md "Servis planı (V29)"): servis planı, tatil
-- takvimi, plandan üretilen seferler.

-- Güzergâh başına kalıcı plan; seferler bundan üretilir. Kesişme (aynı güzergâh; aynı araç/şoför/hostes) kontrolleri
-- servis katmanında SERIALIZABLE transaction içinde yapılır.
CREATE TABLE service_plan (
    id                  BIGSERIAL PRIMARY KEY,
    route_id            BIGINT      NOT NULL REFERENCES route (id),
    vehicle_id          BIGINT      NOT NULL REFERENCES vehicle (id),
    driver_id           BIGINT      NOT NULL REFERENCES driver (id),
    hostess_id          BIGINT      REFERENCES hostess (id),
    planned_start_time  TIME,
    -- bit 0 = Pazartesi … bit 6 = Pazar
    weekdays            SMALLINT    NOT NULL,
    valid_from          DATE        NOT NULL,
    valid_to            DATE,
    version             INTEGER     NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_service_plan_weekdays CHECK (weekdays BETWEEN 1 AND 127),
    CONSTRAINT chk_service_plan_valid_range CHECK (valid_to IS NULL OR valid_to >= valid_from)
);

CREATE INDEX idx_service_plan_route_valid_from ON service_plan (route_id, valid_from);

CREATE TRIGGER trg_service_plan_updated_at
    BEFORE UPDATE ON service_plan
    FOR EACH ROW
    EXECUTE FUNCTION set_updated_at();

-- Tatil günleri: plandan sefer üretilmez.
CREATE TABLE service_holiday (
    id            BIGSERIAL PRIMARY KEY,
    holiday_date  DATE         NOT NULL,
    name          VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_service_holiday_date UNIQUE (holiday_date)
);

-- Sefer ↔ plan bağı ve "elle değiştirildi" bayrağı (plan güncellemesi elle değiştirilmiş günleri korur).
ALTER TABLE trip
    ADD COLUMN service_plan_id BIGINT REFERENCES service_plan (id) ON DELETE SET NULL,
    ADD COLUMN manually_modified BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_trip_service_plan_date ON trip (service_plan_id, business_date);
