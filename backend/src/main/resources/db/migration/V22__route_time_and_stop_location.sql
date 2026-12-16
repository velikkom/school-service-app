-- Servis operasyonu tasarımı (2026-12-16, kullanıcı onayı):
-- 1) Güzergâh "sabahçı/akşamcı" yerine yön + saatle tanımlanır. Yön değerleri korunur, anlamları:
--    MORNING = Toplama (ev → okul), AFTERNOON = Dağıtım (okul → ev). target_time: Toplamada okula varış,
--    Dağıtımda okuldan çıkış saati. Eski kayıtlarda NULL kalabilir.
ALTER TABLE route ADD COLUMN target_time TIME NULL;

-- 2) Sefer çakışması artık "aynı gün + aynı yön" değil, aynı gün saat aralığı örtüşmesidir (ikili öğretimde aynı
--    yönde iki sefer olabilir). Denetim uygulama katmanında (SERIALIZABLE) yapılır; eski tekil kısıtlar kalkar.
ALTER TABLE trip DROP CONSTRAINT uq_trip_vehicle_date_direction;
ALTER TABLE trip DROP CONSTRAINT uq_trip_driver_date_direction;
CREATE INDEX idx_trip_vehicle_date ON trip (vehicle_id, business_date);
CREATE INDEX idx_trip_driver_date ON trip (driver_id, business_date);

-- 3) Durak konumu (haritadaki iğne) ve şoföre tarif notu ("Çıtır Ekmek Fırını yanı").
ALTER TABLE stop
    ADD COLUMN latitude  NUMERIC(9, 6) NULL,
    ADD COLUMN longitude NUMERIC(9, 6) NULL,
    ADD COLUMN note      VARCHAR(300)  NULL;

ALTER TABLE stop
    ADD CONSTRAINT chk_stop_lat_lng_pair CHECK ((latitude IS NULL) = (longitude IS NULL)),
    ADD CONSTRAINT chk_stop_latitude CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    ADD CONSTRAINT chk_stop_longitude CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180);
