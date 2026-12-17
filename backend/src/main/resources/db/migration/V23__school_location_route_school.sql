-- Sprint 4 — okul konumu ve güzergâhın okulu (2026-12-17, kullanıcı onayı; docs/API.md §7, §20, §26):
-- 1) Okulun haritadaki yeri. Durak konumuyla (V22) aynı kural: ikisi birlikte, aralık denetimli.
ALTER TABLE school
    ADD COLUMN latitude  NUMERIC(9, 6) NULL,
    ADD COLUMN longitude NUMERIC(9, 6) NULL;

ALTER TABLE school
    ADD CONSTRAINT chk_school_lat_lng_pair CHECK ((latitude IS NULL) = (longitude IS NULL)),
    ADD CONSTRAINT chk_school_latitude CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    ADD CONSTRAINT chk_school_longitude CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180);

-- 2) Güzergâhın okulu (isteğe bağlı). Toplamada güzergâh bu okulda biter, Dağıtımda bu okuldan başlar.
--    Pasif okul da bağlı kalabilir (bağ engellenmez).
ALTER TABLE route ADD COLUMN school_id BIGINT NULL REFERENCES school (id);
CREATE INDEX idx_route_school_id ON route (school_id);
