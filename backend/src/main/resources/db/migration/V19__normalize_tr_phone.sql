-- Telefon numaraları tek biçimde saklanır: 0XXXXXXXXXX (baştaki 0 hariç 10 hane, ayraçsız).
-- Gösterim ("0 5XX XXX XX XX") istemcide üretilir; yeni yazımlar TrPhone.normalize ile bu biçime çevrilir.
-- Bu göç mevcut satırları aynı biçime çeker. Kurala uymayan değerlere dokunulmaz (veri kaybı olmasın);
-- boş metinler NULL yapılır.

UPDATE app_user SET phone = NULL WHERE phone IS NOT NULL AND btrim(phone) = '';
UPDATE app_user
SET phone = regexp_replace(regexp_replace(phone, '\D', '', 'g'), '^(0090|90|0)?([1-9][0-9]{9})$', '0\2')
WHERE regexp_replace(phone, '\D', '', 'g') ~ '^(0090|90|0)?[1-9][0-9]{9}$';

UPDATE parent SET phone = NULL WHERE phone IS NOT NULL AND btrim(phone) = '';
UPDATE parent
SET phone = regexp_replace(regexp_replace(phone, '\D', '', 'g'), '^(0090|90|0)?([1-9][0-9]{9})$', '0\2')
WHERE regexp_replace(phone, '\D', '', 'g') ~ '^(0090|90|0)?[1-9][0-9]{9}$';

UPDATE school SET phone = NULL WHERE phone IS NOT NULL AND btrim(phone) = '';
UPDATE school
SET phone = regexp_replace(regexp_replace(phone, '\D', '', 'g'), '^(0090|90|0)?([1-9][0-9]{9})$', '0\2')
WHERE regexp_replace(phone, '\D', '', 'g') ~ '^(0090|90|0)?[1-9][0-9]{9}$';

UPDATE institution_settings SET phone = NULL WHERE phone IS NOT NULL AND btrim(phone) = '';
UPDATE institution_settings
SET phone = regexp_replace(regexp_replace(phone, '\D', '', 'g'), '^(0090|90|0)?([1-9][0-9]{9})$', '0\2')
WHERE regexp_replace(phone, '\D', '', 'g') ~ '^(0090|90|0)?[1-9][0-9]{9}$';
