-- Güvenlik denetimi D-7 / D-1: T.C. kimlik numarası ve sağlık notu uygulama katmanında AES-256-GCM ile
-- şifrelenir (format "enc:v1:<base64>"). Tekillik ve arama, aynı anahtardan türetilen HMAC-SHA256 "kör
-- indeks" (tc_no_hash) ile yapılır; düz T.C. no artık indekslenmez. Mevcut düz metin satırlar bir sonraki
-- Java migration'da (V17) DATA_ENCRYPTION_KEY ile şifrelenir.

ALTER TABLE student ALTER COLUMN tc_no TYPE VARCHAR(512);
ALTER TABLE parent  ALTER COLUMN tc_no TYPE VARCHAR(512);

ALTER TABLE student ADD COLUMN tc_no_hash VARCHAR(64);
ALTER TABLE parent  ADD COLUMN tc_no_hash VARCHAR(64);

-- D-1: veli öz-kaydında girilen T.C. no başka bir öğrencide kayıtlıysa başvuru veliye FARKLI bir sonuç
-- göstermeden alınır; öğrenci satırı kör indekssiz ve tc_conflict=true ile açılır, sözleşme onayı ADMIN
-- incelemesine kadar engellenir.
ALTER TABLE student ADD COLUMN tc_conflict BOOLEAN NOT NULL DEFAULT FALSE;

DROP INDEX IF EXISTS uq_student_tc_no;
DROP INDEX IF EXISTS uq_parent_tc_no;
CREATE UNIQUE INDEX uq_student_tc_no_hash ON student (tc_no_hash) WHERE tc_no_hash IS NOT NULL;
CREATE UNIQUE INDEX uq_parent_tc_no_hash ON parent (tc_no_hash) WHERE tc_no_hash IS NOT NULL;
CREATE INDEX idx_student_tc_conflict ON student (tc_conflict) WHERE tc_conflict;
