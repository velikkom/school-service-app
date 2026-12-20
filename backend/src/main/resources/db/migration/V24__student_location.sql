-- Sprint 7 — öğrencinin ev konumu (2026-12-20, kullanıcı onayı; docs/API.md §3, §8 "Otomatik atama önerisi"):
-- Okul (V23) ve durak (V22) konumuyla aynı kural: ikisi birlikte, aralık denetimli. Otomatik atama önerisi
-- mesafeyi bununla hesaplar; konumsuz ev (HOME) duraklarına kopyalanır. İndeks yok (hesap bellek içinde).
ALTER TABLE student
    ADD COLUMN latitude  NUMERIC(9, 6) NULL,
    ADD COLUMN longitude NUMERIC(9, 6) NULL;

ALTER TABLE student
    ADD CONSTRAINT chk_student_lat_lng_pair CHECK ((latitude IS NULL) = (longitude IS NULL)),
    ADD CONSTRAINT chk_student_latitude CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    ADD CONSTRAINT chk_student_longitude CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180);
