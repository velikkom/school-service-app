-- Araç–şoför sabit ataması ve araç türü (2026-12-13, kullanıcı talebi).
--  * COMPANY (şirket aracı): sabit şoför isteğe bağlı; bir şirket şoförüne birden çok araç atanabilir.
--  * RENTED_WITH_DRIVER (şoförüyle kiralık): sabit şoför zorunlu; o şoför başka hiçbir araca atanamaz
--    (bu "başka araç yok" kuralı uygulama katmanında; kiralık–kiralık çakışmasını ayrıca kısmi unique indeks korur).
-- Seferdeki (trip) eşleşme trip.driver_id'de kalır; kiralık araçta da şoför gelemezse o sefere yedek yazılabilir.
ALTER TABLE vehicle
    ADD COLUMN ownership_type     VARCHAR(30) NOT NULL DEFAULT 'COMPANY',
    ADD COLUMN assigned_driver_id BIGINT      NULL REFERENCES driver (id) ON DELETE SET NULL;

ALTER TABLE vehicle
    ADD CONSTRAINT chk_vehicle_ownership_type CHECK (ownership_type IN ('COMPANY', 'RENTED_WITH_DRIVER')),
    ADD CONSTRAINT chk_vehicle_rented_has_driver
        CHECK (ownership_type <> 'RENTED_WITH_DRIVER' OR assigned_driver_id IS NOT NULL);

CREATE INDEX idx_vehicle_assigned_driver_id ON vehicle (assigned_driver_id);

CREATE UNIQUE INDEX uq_vehicle_rented_driver ON vehicle (assigned_driver_id)
    WHERE ownership_type = 'RENTED_WITH_DRIVER';
