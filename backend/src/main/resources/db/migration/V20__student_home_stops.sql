-- 2026-12-13: öğrencinin evi kendi durağıdır. Öğrenci bir güzergâha atanınca adresinden bir HOME durağı
-- oluşturulur ya da aynı adresteki mevcut durak (kardeşler) yeniden kullanılır. Elle açılan ortak duraklar
-- (okul kapısı, buluşma noktası) MANUAL kalır; mevcut tüm duraklar MANUAL sayılır.
ALTER TABLE stop ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'MANUAL';
ALTER TABLE stop ADD COLUMN address_key VARCHAR(64);
ALTER TABLE stop ADD COLUMN address_text VARCHAR(500);

ALTER TABLE stop ADD CONSTRAINT chk_stop_kind CHECK (kind IN ('HOME', 'MANUAL'));
ALTER TABLE stop ADD CONSTRAINT chk_stop_home_address CHECK (kind = 'MANUAL' OR address_key IS NOT NULL);

-- Bir güzergâhta aynı adres için tek ev durağı (kardeşler aynı durağı paylaşır).
CREATE UNIQUE INDEX uq_stop_route_home_address ON stop (route_id, address_key) WHERE kind = 'HOME';
