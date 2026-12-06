-- Güvenlik düzeltmeleri (docs/SECURITY_REMEDIATION_REPORT.md): oturum iptali/refresh rotasyonu (D-5),
-- kayıt talebinde parolanın e-posta doğrulamasından sonra belirlenmesi (Y-1) ve sosyal hesap bağlama
-- kaydı (O-3). Uygulanmış migration'lar DEĞİŞTİRİLMEZ; tüm şema değişiklikleri burada yapılır.

-- ---------------------------------------------------------------------------------------------
-- D-5: access token sürümü. Parola değişikliği/sıfırlama, rol veya aktiflik değişikliğinde artırılır;
-- JWT'deki "ver" talebi bu değerle eşleşmezse token reddedilir.
-- ---------------------------------------------------------------------------------------------
ALTER TABLE app_user ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0;

-- D-5: refresh token rotasyonu. Bir oturum (family_id) boyunca her yenilemede yeni token üretilir,
-- eskisi rotated_at ile işaretlenir. Kısa bir eşzamanlılık penceresi dışında eski token tekrar
-- kullanılırsa tüm aile iptal edilir. Access token'daki "sid" talebi family_id'dir (logout kapsamı).
ALTER TABLE refresh_token ADD COLUMN family_id UUID;
ALTER TABLE refresh_token ADD COLUMN rotated_at TIMESTAMPTZ;
ALTER TABLE refresh_token ADD COLUMN remember_me BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE refresh_token SET family_id = gen_random_uuid() WHERE family_id IS NULL;
ALTER TABLE refresh_token ALTER COLUMN family_id SET NOT NULL;
CREATE INDEX idx_refresh_token_family_active ON refresh_token (family_id) WHERE revoked_at IS NULL;

-- ---------------------------------------------------------------------------------------------
-- Y-1: kayıt parolası artık talep oluşturulurken DEĞİL, e-posta sahipliği doğrulanırken belirlenir.
-- ---------------------------------------------------------------------------------------------
ALTER TABLE registration_request ALTER COLUMN password_hash DROP NOT NULL;

-- Güvenli geçiş: daha önce oluşturulmuş ve sonuçlanmamış taleplerdeki parola, e-posta sahibinin değil
-- talebi en son gönderen kişinin olabilir. Bu parolalar silinir:
--  * PENDING_EMAIL_VERIFICATION: e-posta sahibi doğrulama linkine tıkladığında yeni parolasını belirler.
--  * EMAIL_VERIFIED: ADMIN onayında hesap kullanılamaz bir parolayla açılır ve e-posta adresine parola
--    belirleme (sıfırlama) linki gönderilir (bkz. RegistrationRequestServiceImpl#approve).
-- Sosyal girişle açılan talepler zaten kullanılamaz rastgele parola taşıdığından aynı akış güvenlidir.
UPDATE registration_request
   SET password_hash = NULL
 WHERE status IN ('PENDING_EMAIL_VERIFICATION', 'EMAIL_VERIFIED');

-- Aynı e-posta için aynı anda yalnızca BİR açık (sonuçlanmamış) talep olabilir. Eşzamanlı isteklerin
-- ikinci satır açmasını veritabanı da engeller. Mevcut yinelenen açık talepler (varsa) en yenisi
-- korunarak reddedilir; kişisel veri içermeyen sabit bir gerekçe yazılır.
UPDATE registration_request r
   SET status = 'REJECTED',
       rejected_at = now(),
       rejection_reason = 'Yinelenen açık talep (V15 güvenlik geçişi)'
 WHERE r.status IN ('PENDING_EMAIL_VERIFICATION', 'EMAIL_VERIFIED')
   AND EXISTS (
        SELECT 1 FROM registration_request newer
         WHERE lower(newer.email) = lower(r.email)
           AND newer.status IN ('PENDING_EMAIL_VERIFICATION', 'EMAIL_VERIFIED')
           AND newer.id > r.id);

CREATE UNIQUE INDEX uq_registration_request_open_email
    ON registration_request (lower(email))
    WHERE status IN ('PENDING_EMAIL_VERIFICATION', 'EMAIL_VERIFIED');

-- Onaylanmış ya da bekleyen talebe bağlı olmayan, reddedilmiş taleplerin doğrulama token'ları kullanılamaz.
UPDATE registration_verification_token t
   SET used_at = now()
  FROM registration_request r
 WHERE t.registration_request_id = r.id
   AND t.used_at IS NULL
   AND r.status IN ('REJECTED', 'APPROVED');

-- ---------------------------------------------------------------------------------------------
-- O-3: sosyal hesap bağlama kaydı. Sağlayıcı kimliği yalnızca BFF'in OAuth akışından (INTERNAL_SERVICE_KEY
-- ile doğrulanmış social-login çağrısı) gelir; kısa ömürlü, tek kullanımlıktır ve hedef kullanıcıya bağlıdır.
-- Tarayıcıya yalnızca rastgele bileti (ham değer) imzalı HttpOnly çerez içinde gider; DB'de SHA-256 özeti tutulur.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE social_link_ticket (
    id                BIGSERIAL PRIMARY KEY,
    ticket_hash       VARCHAR(128) NOT NULL,
    user_id           BIGINT       NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    provider          VARCHAR(20)  NOT NULL,
    provider_user_id  VARCHAR(255) NOT NULL,
    email             VARCHAR(255),
    expires_at        TIMESTAMPTZ  NOT NULL,
    used_at           TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_social_link_ticket_hash UNIQUE (ticket_hash),
    CONSTRAINT chk_social_link_ticket_provider CHECK (provider IN ('GOOGLE', 'FACEBOOK', 'X'))
);

CREATE INDEX idx_social_link_ticket_user_id ON social_link_ticket (user_id);

CREATE TRIGGER trg_social_link_ticket_updated_at
    BEFORE UPDATE ON social_link_ticket
    FOR EACH ROW
    EXECUTE FUNCTION set_updated_at();
