# Güvenlik Düzeltme Raporu

**Depo:** velikkom/school-service-app · **Temel:** `main` @ `8a8d399` · **Tarih:** 2026-12-01 (düzeltme), 2026-12-06 (PR hazırlığı ve migration provası)
**Kapsam:** İki denetim raporundaki bulguların giderilmesi. Değişiklikler commit edilmedi, push veya deploy yapılmadı.

| Rapor | Konum | Bu raporda |
| --- | --- | --- |
| Rapor 1 (doğrulanmış denetim) | `docs/SECURITY_AUDIT_REPORT.md` | Takip kimliği (ilk sütun) |
| Rapor 2 (ilk kod incelemesi) | Claude Doc "school-service-app Güvenlik Denetimi Raporu" | Karşılık (ikinci sütun) |

Aynı kök nedene bağlı bulgular bir kez düzeltildi; karşılıklar her satırda ayrıca yazıldı.

## Özet

Rapor 1'deki 1 Kritik ve 3 Yüksek bulgunun tamamı (K-1, Y-1, Y-2, Y-3) kapatıldı ve testlerle doğrulandı. 5 Orta ve 9 Düşük bulgu da düzeltildi; S-2 ve S-3 de kapatıldı.
Açık kalan tek madde S-1 (Spring Boot 3.3.5 bağımlılık advisory'leri; ayrı bağımlılık yükseltme işi). U-4 üretim ortamı doğrulaması bekliyor. U-3 mevcut BFF regresyon testi kapsamında kısmen doğrulandı.
V14 seviyesindeki geliştirme yedeği ayrı bir PostgreSQL veritabanında V15–V18'e yükseltilerek prova edildi (bkz. "Migration provası").
Son halde (2026-12-06, Windows): backend 368 geçti / 0 başarısız / 0 atlandı, Vitest 119 / 0 / 0, lint 0 hata, production build başarılı. E2E: 15 geçti, 0 başarısız, 1 atlandı (`s3-screens.spec.js:24`, yalnız `E2E_SCREENS=1` ile çalışan ekran görüntüsü taraması; çalışmadığı için geçmiş sayılmadı). İlk koşuda 1 başarısızlık vardı: `s3-student-account.spec.js` D-5 davranışına göre güncellenmemişti; düzeltildi ve tekrar koşuldu.

| Durum | Bulgular |
| --- | --- |
| Düzeltildi ve doğrulandı | K-1, Y-1, Y-2, Y-3, O-1, O-2, O-3, O-4, O-5, D-1 … D-9, S-2, S-3, U-2, U-5 |
| Kısmen doğrulandı | U-3 |
| Doğrulanamadı | U-4 (üretim ortamı doğrulaması bekliyor) |
| Açık | S-1 |
| Zaten düzeltilmiş | — |

## Ortam ve yöntem

- Bulut ortamı: Linux, JDK 17, Node.js, Docker 29 (Testcontainers 1.20.2 için dockerd `DOCKER_MIN_API_VERSION=1.24` ile başlatıldı). Testler geçici PostgreSQL 16.4 container'ı ve sentetik kayıtlarla çalıştı; canlı servis, üretim veritabanı veya gerçek kullanıcı verisi kullanılmadı.
- Windows doğrulaması: Kullanıcının bilgisayarındaki temiz kopya `C:\programs\_verify\ssp-main-8a8d399` (HEAD 8a8d399) üzerinde yama uygulanarak (SHA-256 doğrulandı, commit yok) `mvnw.cmd -B test`, `npm ci`, Vitest, lint, `npm run build`, izole E2E (`scripts\e2e.ps1 -Runs 1`) ve OSV sorgusu çalıştırıldı. Eski çalışma kopyası `C:\programs\school-service-platform` kullanılmadı. Bu makinede Java 17.0.12 varsayılan Temp klasöründe AF_UNIX soketi açamadığı için (yamasız bir denemede de aynı hata) ilk backend koşusu 316 hata verdi; yalnızca koşu ortamında `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=...` ayarıyla tekrar koşuldu, depoda dosya değişmedi.
- Değişiklikten önceki temel durum (aynı commit): backend 300/300, Vitest 88/88, lint 0 hata, `next build` başarılı.
- Bu rapordaki test sayıları çalıştırılan komutların çıktısından alındı. Çalışmayan test geçmiş sayılmadı.

## Bulgu bazında sonuçlar

### K-1 / K-1 — Örnek veya zayıf `JWT_SECRET` (Kritik)
Aynı kök neden: O-2 / O-3 ve O-4 / O-5 (aşağıda).

- **Risk:** Repodaki örnek sırla imzalanan sahte bir ADMIN token'ı kabul ediliyordu.
- **Değişiklik:** `JWT_SECRET` artık Base64 olmalı, en az 32 bayt ve yeterli çeşitlilikte olmalı; örnek değerler (`REPLACE_WITH_…`, `change-me` vb.) ve düz metin geri dönüşü reddediliyor. Hata mesajları değeri içermiyor. Açılışta ayrıca `DB_PASSWORD` (örnek değer yasak, prod'da zorunlu), `INTERNAL_SERVICE_KEY` (tanımlıysa veya prod'da en az 32 karakter), bootstrap admin şifresi (örnek değer yasak, şifre politikası) ve `DATA_ENCRYPTION_KEY` doğrulanıyor. `prod` profili `dev`/`test` ile birlikte açılamıyor.
- **Dosyalar:** `backend/.../common/config/secrets/SecretPolicy.java`, `StartupConfigurationValidator.java`, `auth/security/JwtProperties.java`, `auth/service/AdminBootstrapRunner.java`, `.env.example`, `README.md`, `docs/SECURITY.md` ("Sırları üretme ve döndürme").
- **Testler:** `JwtPropertiesTest`, `SecretAndStartupPolicyTest` (birim); `StartupSecretsContextTest` gerçek Spring bağlamıyla örnek JWT sırrı, eksik alan şifreleme anahtarı ve zayıf iç anahtarla uygulamanın **açılmadığını**, geçerli yapılandırmayla boş şemada **açıldığını** doğruluyor. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Geçiş:** Düz metin (Base64 olmayan) `JWT_SECRET` kullanan kurulumlar açılmaz; yeni anahtar üretilmeli. Örnek sır daha önce kullanıldıysa `docs/SECURITY.md` adımları uygulanmalı: yeni anahtar, `UPDATE refresh_token SET revoked_at = now() WHERE revoked_at IS NULL;`, `UPDATE app_user SET token_version = token_version + 1;`, ADMIN hesaplarının ve `audit_log`'un incelenmesi.
- **Durum:** Düzeltildi ve doğrulandı

### Y-1 / Y-1 — Doğrulama bekleyen kayıt talebinin şifresinin üzerine yazılması (Yüksek)
- **Risk:** Kurbanın e-postasıyla yeni talep göndererek bekleyen talebin şifresi değiştirilebiliyordu; onaylanan hesap saldırganın şifresiyle açılıyordu.
- **Değişiklik:**
  - Kayıt talebi artık şifre almıyor (`{firstName, lastName, email}`). Şifre, e-posta bağlantısı açıldıktan sonra doğrulama sayfasında belirleniyor (`{token, password, passwordConfirm}`).
  - Açık bir talep tekrar gönderimle **değiştirilmiyor**; bekleyen talepte yalnızca e-posta sahibine yeni bağlantı gidiyor (15 dakikada en fazla 3), doğrulanmış talepte hiçbir şey yapılmıyor. `REJECTED` geçmiş korunup yeni talep açılıyor.
  - Eşzamanlılık: e-posta başına `pg_advisory_xact_lock` ve tek açık talep için kısmi tekil indeks; token tek kullanımlık (atomik claim) ve talep satırı kilitlenerek ilerleniyor. Reddedilen doğrulama (şifre uyuşmazlığı, zayıf şifre) token'ı tüketmiyor.
  - ADMIN onayı ve reddi `audit_log`'a yazılıyor. Şifresi olmayan eski talep onaylanınca kullanıcıya 24 saatlik şifre belirleme bağlantısı gidiyor.
  - Arayüz: kayıt formundan şifre alanları kaldırıldı; doğrulama sayfası şifre formuna dönüştü (otomatik gönderim yok).
- **Dosyalar:** `auth/service/impl/RegistrationRequestServiceImpl.java`, `auth/repository/RegistrationRequestRepository.java`, `RegistrationVerificationTokenRepository.java`, `auth/dto/request/RegistrationRequestCreateRequest.java`, `VerifyEmailRequest.java`, `PasswordManagementServiceImpl.java` (`sendPasswordSetupLink`), `frontend/src/features/auth/components/PublicAuthForms.jsx`, `schemas/authSchemas.js`, `app/api/auth/register-requests/verify-email/route.js`.
- **Migration (V15):** `password_hash` nullable; doğrulanmamış/onaylanmamış taleplerdeki şifre hash'leri silinir (üzerine yazılmış olabilirler); aynı e-postanın eski yinelenen açık talepleri `REJECTED` yapılır; reddedilmiş/onaylanmış taleplerin kullanılmamış token'ları geçersizleşir.
- **Testler:** `RegistrationRequestControllerTest` (tekrar gönderim talebi değiştirmez, doğrulanmış talep değişmez, bağlantı sınırı, ret sonrası yeni başvuru, 4 paralel talepte tek açık talep, doğrulamada seçilen şifre, uyuşmaz/zayıf şifrede token korunur, aynı token'la 2 paralel doğrulamada tek başarı, eski şifresiz talep onayında şifre belirleme bağlantısı, uçtan uca onay ve giriş); `SecurityMigrationUpgradeTest` (V14 verisi üzerinde geçiş); Vitest `authSchemas.test.js`; Playwright senaryoları yeni akışa uyarlandı. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### Y-2 / Y-2 — Hız sınırlama: hedefli kilitleme ve X-Forwarded-For ile atlatma (Yüksek)
- **Risk:** Sayaç fiilen e-postaya bağlıydı (BFF IP iletmiyordu), biri herkesin girişini kilitleyebiliyordu; doğrudan backend erişiminde sahte XFF ile sınırsız deneme yapılabiliyordu.
- **Değişiklik:**
  - Backend istemci IP'sini yalnızca `X-SSP-Client-IP` + geçerli `X-Internal-Service-Key` birlikte geldiğinde kabul ediyor (sabit zamanlı karşılaştırma, yalnızca IP literal'i); aksi halde TCP adresi. `X-Forwarded-For` yok sayılıyor, `forward-headers-strategy: none`.
  - BFF IP'yi XFF zincirinin sağından `TRUSTED_PROXY_HOPS` kadar içeriden okuyor (istemcinin yazdığı değerler solda kalır) ve anahtarla backend'e iletiyor.
  - Ayrı sayaçlar: giriş (istemci+hesap 5; istemci başına başarısız 50), şifremi unuttum, kayıt, şifre sıfırlama ve e-posta doğrulama için istemci ve istemci+hesap kovaları. Başka istemciden gelen meşru giriş kilitlenmiyor.
  - Bellek: LRU ile en fazla `max-keys` (100 000) anahtar, süresi dolan anahtarlar atılıyor.
- **Dosyalar:** `auth/security/ClientIpResolver.java`, `auth/service/RateLimiterService.java`, `RateLimitBucket.java`, `RateLimitProperties.java`, `AuthController.java`, `frontend/src/lib/auth/clientIp.js`, `proxyHandler.js`.
- **Testler:** `RateLimiterIsolationTest` (birim: istemci izolasyonu, kova bağımsızlığı, yalnız başarısız sayım, bellek sınırı, başlık güveni); `AuthSessionHardeningTest.forwardedForHeaderFromClientIsIgnored_butProvenClientIpIsolatesLockout` (entegrasyon); Vitest `clientIp.test.js`, `publicPostGuard.test.js` (BFF'in kanıtlanmış IP iletimi). **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Kalan risk / çoklu instance:** Sayaçlar süreç içi; birden fazla backend instance'ında paylaşılmaz (Redis/Bucket4j veya PostgreSQL tabanlı sayaç gerekir). Çok sayıda IP'den dağıtık deneme tam engellenmez; CAPTCHA veya MFA önerilir. Next.js yalnızca ters proxy üzerinden erişilebilir olmalı ve `TRUSTED_PROXY_HOPS` doğru ayarlanmalı.
- **Durum:** Düzeltildi ve doğrulandı

### Y-3 / O-1 — Yoklamada güzergâh/yolcu listesi ve sefer durumu kontrolü (Yüksek)
U-5 (HOSTESS senaryosu) aynı kök nedenle birlikte kapatıldı.

- **Risk:** Herhangi bir sefere atanmış görevli başka güzergâhtaki öğrenci için biniş/iniş/devamsızlık yazabiliyordu.
- **Değişiklik:** Yazma için üç koşul: görevli sefere atanmış (aksi 404), öğrenci seferin yolcu listesinde (aynı hat, yön ve sefer tarihinde geçerli atama; aksi 404) ve sefer `IN_PROGRESS` (aksi 409). Görevli okumaları aynı yolcu listesi koşuluyla süzülüyor; uygunsuz bir mevcut satır okuma yetkisi vermiyor. Görevli düzeltme talepleri de yolcu listesi koşuluna bağlandı; tamamlanmış sefer için meşru düzeltme akışı korunuyor.
- **Dosyalar:** `attendance/service/impl/AttendanceEventServiceImpl.java`, `AttendanceCorrectionServiceImpl.java`, `attendance/repository/AttendanceEventSpecifications.java`.
- **Testler:** `AttendanceAuthorizationBoundaryTest` (DRIVER ve HOSTESS için meşru kayıt; listede olmayan, ataması bitmiş, başka yön/hat öğrenci; başlamamış/tamamlanmış sefer; atanmamış görevli; her reddedilen yazmada `attendance_event` satır sayısının değişmediği; uygunsuz satırın okumayı açmadığı; düzeltme talebi sınırı ve meşru geçmiş sefer düzeltmesi). Mevcut `AttendanceEventControllerTest` ve `AbsenceNoticeAndCorrectionTest` fikstürleri yeni kurala uyarlandı (sefer başlatıldı, öğrenci yolcu listesine eklendi). **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Davranış değişikliği:** Canlı yoklama yalnızca başlamış seferde yazılır. Geçmiş sefer değişiklikleri düzeltme talebiyle yapılır.
- **Durum:** Düzeltildi ve doğrulandı

### O-1 / O-2 — Login CSRF (Orta)
U-3 ile ilişkili.

- **Değişiklik:** Oturum öncesi tüm BFF POST uçları (giriş, şifremi unuttum, şifre sıfırlama, kayıt talebi, e-posta doğrulama) `application/json` gövde, `Sec-Fetch-Site: same-origin|none` ve izinli `Origin` şartı arıyor; aksi halde `403 CSRF_ORIGIN_INVALID`. Reddedilen istekte backend çağrılmıyor, çerez yazılmıyor.
- **Dosyalar:** `frontend/src/lib/auth/publicPostGuard.js` ve ilgili beş route.
- **Testler:** Vitest `publicPostGuard.test.js` (form, text/plain, başka origin, cross-site, same-site reddi; reddedilen girişte `fetch` çağrılmaz ve `set-cookie` yok; geçerli girişte çerez yazılır). **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### O-2 / O-3 — `BFF_COOKIE_SECRET` sabit geri dönüş değeri (Orta)
- **Değişiklik:** Koda gömülü değer kaldırıldı. Production'da sır yoksa veya zayıfsa sunucu açılışta duruyor (`src/instrumentation.js`). Tanımlı ama zayıf değer geliştirmede de reddediliyor; hiç tanımlı değilse geliştirmede süreç başına rastgele sır üretiliyor. `INTERNAL_SERVICE_KEY` production'da zorunlu.
- **Dosyalar:** `frontend/src/lib/auth/env.js`, `src/instrumentation.js`, `csrf.js`, `oauth.js`, `frontend/.env.example`.
- **Testler:** Vitest `envSecrets.test.js`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### O-3 / O-4 — Sosyal hesap bağlamada gövdedeki kimliğe güvenilmesi (Orta)
- **Değişiklik:** `POST /api/auth/social-link` artık yalnızca `{linkTicket}` alıyor. Bilet, doğrulanmış OAuth akışında (`social-login`, iç anahtarla) üretilip hash'i saklanıyor; kullanıcıya bağlı, 10 dakika geçerli ve tek kullanımlık (atomik claim). BFF bileti imzalı geçici çerezde taşıyor.
- **Dosyalar:** `auth/entity/SocialLinkTicket.java`, `SocialLinkTicketRepository.java`, `SocialAuthServiceImpl.java`, `frontend/src/app/api/auth/social/[provider]/callback/route.js`, `app/api/auth/social-link/route.js`, `lib/auth/oauth.js`. Migration V15: `social_link_ticket` tablosu.
- **Testler:** `SocialAuthControllerTest` (meşru bağlama, tek kullanım, başka kullanıcının bileti reddedilir ve kimlik oluşmaz, süresi dolmuş ve uydurma bilet, başka kullanıcıya bağlı kimlik 409, oturumsuz 401). **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### O-4 / O-5 — Varsayılan `dev` profili, açık Swagger, 0.0.0.0 portları (Orta)
- **Değişiklik:** Varsayılan profil `prod`; Swagger varsayılan kapalı, `prod`'da her koşulda kapalı; backend varsayılan `127.0.0.1` (`SERVER_ADDRESS`); Compose'ta PostgreSQL ve Mailpit portları `127.0.0.1`'e bağlı, `POSTGRES_PASSWORD` zorunlu.
- **Dosyalar:** `application.yml`, `application-prod.yml`, `compose.yaml`, `.env.example`.
- **Testler:** `docker compose config` çıktısında port bağlamaları `127.0.0.1` olarak doğrulandı; `SecretAndStartupPolicyTest.prodRequiresDbPasswordAndInternalKey`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### O-5 / O-7 — Güvenlik başlıkları ve önbellek (Orta)
S-3 ile birlikte ele alındı.

- **Değişiklik:** Tüm sayfalara CSP (`frame-ancestors 'none'`, `script-src 'self' 'unsafe-inline'`; dev'de ayrıca `unsafe-eval`), `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`, COOP; HSTS production'da veya `HTTPS_ONLY=true` iken. `/api/*` ve tüm BFF passthrough yanıtları `Cache-Control: no-store`. Makbuz/ekstre HTML'i hem yanıt başlığında hem blob içinde betiksiz bir CSP ile açılıyor.
- **Dosyalar:** `frontend/next.config.mjs`, `lib/auth/proxyHandler.js`, `lib/http/document.js`.
- **Testler:** Vitest `responseHeaders.test.js` (no-store, nosniff, makbuz sandbox CSP ve `Content-Disposition` korunması, 204, belge CSP'si, next.config başlıkları). **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Kalan risk:** Next.js App Router satır içi betik ürettiği için `script-src 'unsafe-inline'` gerekiyor; nonce tabanlı CSP ayrı bir çalışma.
- **Durum:** Düzeltildi ve doğrulandı

### D-1 / D-1 — T.C. no varlık kâhini (Düşük)
- **Değişiklik:** Veli öz-kaydında T.C. no başka bir öğrencideyse yanıt ayırt edilemez (201). Öğrenci `tc_conflict=true` ve kör indeks boş olarak açılıyor, ADMIN'lere bildirim gidiyor, sözleşme onayı `409 STUDENT_TC_CONFLICT` dönüyor. ADMIN öğrenci kaydında doğru T.C. no'yu girince bayrak kalkıyor (denetim kaydıyla). ADMIN'in doğrudan öğrenci oluşturmasındaki 409 korunuyor (meşru inceleme).
- **Dosyalar:** `enrollment/service/impl/EnrollmentServiceImpl.java`, `contract/service/impl/ContractServiceImpl.java`, `student/service/impl/StudentServiceImpl.java`. Migration V16: `student.tc_conflict`.
- **Testler:** `EnrollmentControllerTest.create_tcNoAlreadyUsedByAnotherStudent_isIndistinguishable_andBlocksApprovalUntilAdminFixes`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### D-2 / D-2 — PATCH/PUT uçlarında `@Valid` eksikliği (Düşük)
- **Değişiklik:** Kullanıcı, veli, şoför, hostes, güzergâh, durak, atama, sözleşme reddi ve kayıt talebi reddi gövdelerine `@Valid` eklendi. Güncelleme DTO'larına "gönderildiyse boş olamaz" ve uzunluk kuralları kondu; `null` alan değişmiyor (kısmi güncelleme korunuyor).
- **Testler:** `IntegrityAndAuditTest.patchValidationRejectsBlankAndOversizeButKeepsPartialUpdates`, `parentTcNoMustMatchFormatAndBeUnique_withoutLeakingValue`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### D-3 / D-3 — Şifre politikası ve BCrypt 72 bayt sınırı (Düşük)
- **Değişiklik:** En az 10 karakter (Unicode kod noktası), en fazla 72 UTF-8 bayt, tek karakter tekrarı ve yaygın şifreler yasak. Yeni şifre belirlenen her yerde uygulanıyor (değişiklik, sıfırlama, kayıt doğrulama, ADMIN kullanıcı oluşturma, bootstrap). Mevcut kullanıcıların girişi etkilenmiyor (politika yalnızca yeni şifrede). Arayüz şemaları aynı kuralları uyguluyor.
- **Dosyalar:** `common/validation/PasswordPolicy.java`, `ValidPassword.java`, `frontend/src/features/auth/schemas/authSchemas.js`.
- **Testler:** `PasswordPolicyTest`, Vitest `authSchemas.test.js`, mevcut giriş testleri (eski 21 karakterlik test şifreleriyle) geçti. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### D-4 / D-4 — Login süresinden hesap varlığı çıkarımı (Düşük)
- **Değişiklik:** Olmayan hesapta da sabit bir sahte BCrypt hash'i ile aynı doğrulama işi yapılıyor; yanıt ve mesaj aynı. Kayıt akışı her durumda 202 dönüyor ve aynı kilit/sayaç adımlarından geçiyor.
- **Testler:** `LoginTimingEqualizationTest` (olmayan hesapta tam bir `matches` çağrısı; süre ölçümüne dayanmaz), `AuthSessionHardeningTest.loginForUnknownAccountStillRuns401WithoutLeak`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Kalan risk:** Kayıt talebinde mevcut hesap için e-posta gönderilmediğinden küçük bir süre farkı kalabilir; e-posta gönderimi kuyruğa alınırsa kapanır.
- **Durum:** Düzeltildi ve doğrulandı

### D-5 / D-5 — Oturum iptali ve refresh rotasyonu (Düşük)
- **Değişiklik:**
  - Access token `sid` (oturum ailesi) ve `ver` (kullanıcı oturum sürümü) taşıyor; filtre ikisini doğruluyor.
  - Refresh her kullanımda dönüyor (aynı aile, mutlak süre uzamıyor). 30 sn içinde tekrar gelen eski token (paralel sekme/BFF) yalnızca access token alıyor; daha geç gelirse aile kapatılıyor.
  - Çıkış o oturumu, şifre değişikliği/sıfırlama tüm oturumları kapatıyor; rol değişikliği, pasifleştirme ve öğrenci hesap bağı kaldırma da sürümü artırıyor.
  - Test yazarken bulunan hata da düzeltildi: yeniden kullanım tespitindeki aile iptali, 401 ile birlikte geri alınıyordu (`noRollbackFor`).
  - BFF, yanıtta yeni refresh token yoksa mevcut çerezi koruyor.
- **Migration (V15):** `app_user.token_version`, `refresh_token.family_id/rotated_at/remember_me` (mevcut satırlara aile atanır).
- **Testler:** `AuthSessionHardeningTest` (rotasyon, 3 paralel yenilemede oturum korunur ve tek ardıl token, süre sonrası yeniden kullanımda aile ve access token düşer, çıkış yalnız o oturumu kapatır, şifre değişikliği tüm oturumları kapatır). `StudentAccountLinkTest` yeni davranışa uyarlandı. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Davranış değişikliği:** Pasifleştirilip yeniden etkinleştirilen hesabın eski token'ları geçersiz kalır; kullanıcı yeniden giriş yapar.
- **Durum:** Düzeltildi ve doğrulandı

### D-6 / D-6 — Loglarda kişisel veri (Düşük)
- **Değişiklik:** JDBC `logServerErrorDetail=false`; veri bütünlüğü logu yalnızca kısıt adı ve SQLSTATE; beklenmeyen hata ve e-posta servisi logları `LogMasking` ile arındırılıyor; bootstrap ve kimlik doğrulama loglarında e-posta maskeli. Veli T.C. tekilliği veritabanı hatasına düşmeden önceden kontrol ediliyor.
- **Testler:** `SensitiveLoggingTest` (log çıktısı yakalanarak T.C. no ve e-postanın yazılmadığı doğrulanır), `LogMaskingTest`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### D-7 / D-7 — T.C. no ve sağlık notunun düz metin saklanması (Düşük)
- **Değişiklik:** `student.tc_no`, `student.health_note`, `parent.tc_no` AES-256-GCM ile şifreli (`enc:v1:`), anahtarlar `DATA_ENCRYPTION_KEY`'den amaç bazında türetiliyor. Tekillik ve arama HMAC-SHA256 kör indeksi (`tc_no_hash`) ile; indeks her yazmada entity dinleyicisiyle yeniden hesaplanıyor. Önek taşımayan eski değerler okunabiliyor. Anahtar yoksa veya zayıfsa uygulama açılmıyor.
- **Dosyalar:** `common/crypto/SensitiveDataCipher.java`, `EncryptedStringConverter.java`, `BlindIndexListener.java`, `BlindIndexed.java`, `common/crypto/migration/V17__EncryptSensitiveFields.java`, `Student.java`, `Parent.java`, ilgili repository ve servisler.
- **Migration:** V16 (SQL: kolon genişletme, `tc_no_hash`, `tc_conflict`, düz T.C. tekil indeksleri yerine kör indeks tekil indeksleri) ve V17 (Java: mevcut satırları şifreler, idempotent).
- **Testler:** `SensitiveDataCipherTest`, `SecurityMigrationUpgradeTest` (V14 verisi → şifreli değer, kör indeks, idempotent ikinci çalıştırma, indeks değişimi), `IntegrityAndAuditTest.sensitiveFieldsAreEncryptedAtRest_andReadableThroughApi` (diskte şifreli, API'de okunur, tekillik 409, eski düz satır okunur), `SecretAndStartupPolicyTest.dataEncryptionKeyIsRequiredAndValidated`, `StartupSecretsContextTest.missingDataEncryptionKeyPreventsStartup`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Önemli:** Üretime uygulanmadı. Anahtar kaybolursa veriler okunamaz; veritabanı yedeğinden ayrı saklanmalı. Anahtar döndürme aracı yok (yeni sürüm öneki ile migration gerekir).
- **Durum:** Düzeltildi ve doğrulandı

### D-8 / — — Kritik işlemlerin denetim kaydı (Düşük)
Rapor 2'de karşılığı yok.

- **Değişiklik:** Ödeme oluşturma ve iptali (`payment.cancelled_by_user_id` dahil), kullanıcı oluşturma, rol ve aktiflik değişiklikleri, sözleşme oluşturma/güncelleme/iptal/onay/ret, kayıt talebi onay/ret ve T.C. çakışması çözümü `audit_log`'a yazılıyor. Ayrıntıda kişisel veri yok (rol, durum, tutar, kimlikler).
- **Migration:** V18 `payment.cancelled_by_user_id`.
- **Testler:** `IntegrityAndAuditTest.paymentCreateAndCancel_areAuditedWithActor`, `roleAndActiveChanges_areAuditedWithoutPersonalData`. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### D-9 / D-8 — `cross-spawn` 7.0.6 (Düşük)
- **GitHub advisory derecesi** (baz commit'in lock dosyasıyla `npm audit --package-lock-only`): `cross-spawn` 7.0.6 üç kayıttan etkileniyor:
  - GHSA-ghv9-86vm-4v8m — Windows'ta batch dosyası çalıştırırken komut enjeksiyonu; **critical**, CWE-78, etkilenen aralık `>=7.0.0 <7.1.0`.
  - GHSA-m6qr-m48x-3xhh — Windows'ta tırnak öncesi ters bölü ile argüman enjeksiyonu; **high**, CWE-88, `>=7.0.4 <7.1.0`.
  - GHSA-w3gc-668g-rf8f — komut düz bir program adı/yol olmadığında komut enjeksiyonu; **high**, CVSS 8.1, CWE-78, `>=7.0.0 <7.1.1`.
- **Projenin maruziyet değerlendirmesi** (advisory derecesinden ayrı): **düşük**. `cross-spawn` yalnızca geliştirme bağımlılığı (`eslint` üzerinden tek yol); production bundle'a ve sunucuya girmiyor. Tetiklenmesi için geliştirici veya CI makinesinde, Windows'ta, saldırgan kontrolündeki komut/argümanla çalıştırılması gerekir; ESLint bu yolu kullanıcı girdisiyle çağırmıyor. Rapor 1'deki "Düşük" sınıflandırması bu maruziyete dayanır.
- **Değişiklik:** `package-lock.json`'da yalnızca `cross-spawn` girdisi 7.1.2'ye güncellendi (3 satır). `npm audit fix` ilgisiz platform alanlarını da değiştirdiği için kullanılmadı. Çözümlenen zincir: `eslint@9.39.5 → cross-spawn@7.1.2`.
- **Kayıtlar:** `npm ls cross-spawn` → `eslint@9.39.5 → cross-spawn@7.1.2` (tek yol, yalnız dev). 7.1.2 üç kaydı da kapatıyor. `npm audit` (2026-12-01, bulut): 0. `npm audit` (2026-12-06, Windows): critical/high 0, 1 low — `minimatch` 11.0.9, GHSA-3924-r96c-gp9w (CVSS 3.7), yalnız dev, `@typescript-eslint/typescript-estree` üzerinden; bu PR'ın kapsamı dışında, sonraki bağımlılık işinde ele alınmalı.
- **Testler:** lint, Vitest ve build geçti (bulut ve Windows).
- **Durum:** Düzeltildi ve doğrulandı

### S-1, U-1 / O-6 — Maven bağımlılık advisory'leri
- OSV toplu sorgusu Windows'ta çalıştırıldı (bulut ağından api.osv.dev engelli). 100 çalışma zamanı bağımlılığının 20'sinde kayıtlı advisory var; tamamı Spring Boot 3.3.5 hattından geliyor (ör. tomcat-embed-core 10.1.31, spring-webmvc 6.1.14, jackson-databind 2.17.2, logback-core 1.5.11, postgresql 42.7.4, spring-security 6.3.4). Bu çalışmada sürüm yükseltmesi yapılmadı: ilgisiz mimari değişiklik kapsamı dışında ve tüm test paketinin yeniden doğrulanmasını gerektiriyor. Advisory listesi ayrı bir bağımlılık yükseltme işine bırakıldı: Spring Boot'u desteklenen son 3.x yama sürümüne yükseltmek, tüm test paketini koşmak ve OSV sorgusunu tekrarlamak.
- **Durum:** Açık (ayrı bağımlılık yükseltme işi)

### S-2 / — — Ödeme `Idempotency-Key` yeniden kullanımı
- **Değişiklik:** Aynı anahtar yalnızca aynı öğrenci, tutar ve yöntemle aynı ödemeyi döndürüyor; farklı istekte `409 IDEMPOTENCY_KEY_REUSED` (mevcut ödeme ayrıntısı dönmüyor, yeni ödeme oluşmuyor). Aynı anahtarla eşzamanlı istekler öğrenci kilidinden sonra anahtarı tekrar kontrol ediyor.
- **Testler:** `IntegrityAndAuditTest.idempotencyKeyReuseWithDifferentRequest_isRejectedAndLeaksNothing`, mevcut `PaymentControllerTest` idempotency ve eşzamanlılık testleri. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

### S-3 / — — `/dashboard` önbellek başlığı
- **Ölçüm (önce):** Production build (`next start`), geçerli test oturumuyla `GET /dashboard`: 200, `Cache-Control: s-maxage=31536000`, `x-nextjs-cache: HIT`, `x-nextjs-prerender: 1`. Oturum gerektiren sayfalar statik prerender ediliyor ve paylaşılan önbellekte bir yıl tutulabilir durumdaydı (HTML'de kullanıcı adı veya e-posta yoktu; veri `no-store` BFF çağrılarıyla geliyor).
- **Değişiklik:** `frontend/src/app/(protected)/layout.jsx` içinde `export const dynamic = "force-dynamic"`. Oturum gerektiren tüm sayfalar dinamik; build'de yalnızca `/_not-found`, `/kayit-talebi`, `/sifremi-unuttum` statik kaldı (oturumsuz, kişisel veri yok).
- **Ölçüm (sonra):** Aynı koşullarda iki istek: 200, `Cache-Control: no-store, must-revalidate, no-cache, max-age=0, private`; `x-nextjs-cache`/`x-nextjs-prerender` yok. CSP, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`, COOP ve HSTS iki ölçümde de mevcut. Oturumsuz istek 307 → `/login?from=%2Fdashboard`.
- **Testler:** Vitest, lint, build ve Playwright değişiklikten sonra yeniden koşuldu ve geçti.
- **Durum:** Düzeltildi ve doğrulandı

### U-2 / — — Playwright paketi
- Playwright, Windows'taki temiz kopyada izole `ssp_e2e` veritabanıyla (`scripts\e2e.ps1 -Runs 1`, Flyway 18) çalıştırıldı: 15 geçti, 0 başarısız, 1 tasarım gereği atlandı. Geliştirme veritabanında değişen tablo olmadığı doğrulandı. Yeni kayıt akışı, e-posta doğrulamada şifre belirleme ve öğrenci hesap bağı kaldırıldığında oturumun düşmesi E2E'de kapsandı.
- **Durum:** Düzeltildi ve doğrulandı

### U-3 / — — Login CSRF'nin gerçek tarayıcıda denenmesi
- Mevcut BFF regresyon testi kapsamında kaydedildi: `frontend/tests/unit/security/publicPostGuard.test.js` (Origin ve `Sec-Fetch-Site` kontrolleri; form/text-plain/başka origin reddedilir, backend çağrılmaz, çerez yazılmaz). Gerçek tarayıcıda başka bir origin'den form gönderimi denenmedi.
- **Durum:** Kısmen doğrulandı

### U-4 / — — Üretim dağıtım yapılandırması
- Repoda üretim ortamı yok. Kontrol listesi `docs/SECURITY.md` "Üretim kontrol listesi" bölümüne eklendi: profil, sırlar, TLS ve `HTTPS_ONLY`, `TRUSTED_PROXY_HOPS`, ağ kapatma, başlık ve Swagger kontrolü, anahtar yedeği.
- **Durum:** Doğrulanamadı — üretim ortamı doğrulaması bekliyor.

### U-5 / — — HOSTESS ile Y-3
- `AttendanceAuthorizationBoundaryTest` HOSTESS için yazma, ret, okuma ve düzeltme senaryolarını içeriyor. **Sonuç:** bulutta ve Windows'ta tam pakette geçti.
- **Durum:** Düzeltildi ve doğrulandı

## Test sonuçları

| Paket | Değişiklik öncesi | Bulut (Linux) | Windows |
| --- | --- | --- | --- |
| Backend `mvnw test` (Testcontainers, PostgreSQL 16.4) | 300/300 | 368/368 (son tam koşuda 5 test başarısızdı; test kodu düzeltilip bu 5 test tekrar koşuldu ve geçti) | 368/368, 0 hata (`mvnw.cmd -B test`) |
| Vitest | 88/88 | 119/119 (17 dosya) | 119/119 |
| ESLint | 0 hata | 0 hata | 0 hata |
| `next build` (production) | başarılı | başarılı | başarılı |
| `npm audit` | 1 critical (cross-spawn), 1 low | 0 (2026-12-01) | critical/high 0, 1 low — minimatch, dev (2026-12-06) |
| Playwright E2E (izole `ssp_e2e`, Flyway 18) | çalıştırılmadı (bulutta paket yok) | çalıştırılmadı | 15 geçti, 0 başarısız, 1 atlandı (`s3-screens.spec.js:24`, yalnız `E2E_SCREENS=1` ile çalışan ekran görüntüsü taraması; çalışmadığı için geçmiş sayılmadı). İlk koşuda 1 başarısızlık vardı: `s3-student-account.spec.js` D-5 davranışına göre güncellenmemişti; düzeltildi ve tekrar koşuldu |
| OSV (Maven) | engelli | engelli (403) | 20 pakette advisory (S-1) |

Son tur (2026-12-06, Windows, PR kapsamındaki son hal, S-3 düzeltmesi dahil) ayrı sayılarla:

| Paket | Geçen | Başarısız | Atlanan |
| --- | --- | --- | --- |
| Backend `mvnw.cmd -B test` | 368 | 0 | 0 |
| Vitest (17 dosya) | 119 | 0 | 0 |
| ESLint | 0 hata, 0 uyarı | — | — |
| Production build | başarılı | — | — |
| Playwright (`scripts\e2e.ps1 -Runs 1`) | 15 | 0 (0 flaky) | 1 (`s3-screens.spec.js:24`, `E2E_SCREENS=1` olmadan bilerek atlanır) |

Yeni regresyon testleri: backend +68 test (12 yeni test sınıfı ve mevcut sınıflara eklenenler), Vitest 31 test (5 yeni dosya).

## Migration özeti

| Sürüm | Tür | İçerik | Doğrulama |
| --- | --- | --- | --- |
| V15 | SQL | `token_version`; refresh aile/rotasyon kolonları; kayıt talebi şifre geçişi ve tek açık talep indeksi; `social_link_ticket` | Temiz şema (tüm test paketi, `StartupSecretsContextTest`) ve V14 verili mevcut şema (`SecurityMigrationUpgradeTest`) |
| V16 | SQL | T.C. kolon genişletme, `tc_no_hash`, `tc_conflict`, kör indeks tekil indeksleri | Aynı |
| V17 | Java (Spring bean) | Mevcut T.C. ve sağlık notlarını şifreler, kör indeksi doldurur; idempotent | Aynı + ikinci çalıştırma testi |
| V18 | SQL | `payment.cancelled_by_user_id` | Aynı |

### Migration provası (2026-12-06)

- **Kaynak:** Geliştirme veritabanının V14 seviyesindeki `pg_dump` yedeği (yalnız okuma; geliştirme veritabanına migration uygulanmadı, hâlâ V14).
- **Hedef:** Ayrı, geçici PostgreSQL 16.4 container'ı (yalnız `127.0.0.1`). Yamalı backend yalnızca bu veritabanına bağlandı; V15, V16, V17 (Java), V18 sırayla uygulandı, hepsi `success`, son sürüm 18.
- **Kayıt sayıları:** 30 tablonun satır sayıları önce ve sonra aynı (yeni `social_link_ticket` 0 satır; `flyway_schema_history` 14 → 18).
- **Beklenen durum geçişleri:** `registration_request` durum dağılımı değişmedi; doğrulama bekleyen tek talebin `password_hash` değeri beklendiği gibi `NULL` oldu (onaylı/reddedilmiş taleplerde değişiklik yok); yinelenen açık talep yoktu. `refresh_token`: sayı ve iptal durumu değişmedi, `family_id` boş 0. `app_user.token_version` boş 0.
- **Şifreleme:** Dolu `student.tc_no` değerlerinin tamamı `enc:v1:` ile başlıyor, `tc_no_hash` sayısı eşit, düz metin 0, `tc_conflict` 0. Veride dolu sağlık notu ve veli T.C. no yoktu; bu alanlar provada boş kaldı (şifrelemeleri test paketinde, `SecurityMigrationUpgradeTest` ve `IntegrityAndAuditTest` ile doğrulandı).
- **Aynı anahtarla yeniden başlatma:** "Schema up to date", V17 tekrar çalışmadı. Yalnız prova veritabanında oluşturulan geçici ADMIN ile API'den tüm öğrenci ve veli detayları okundu; T.C. no ve sağlık notu değerlerinin özetleri (SHA-256) migration öncesiyle karşılaştırıldı: tümü eşleşti, 0 uyuşmazlık, 0 hata.
- **Farklı anahtar (negatif kontrol):** Uygulama açılıyor, şifreli kayıt okuması 500 ile reddediliyor; logda değer görünmüyor. Bu, `DATA_ENCRYPTION_KEY` kaybının veriyi okunamaz kıldığını doğrular.
- Kişisel veri veya anahtar bu rapora yazılmadı. Yedek ve prova dosyaları yalnız kullanıcının bilgisayarında tutuluyor; prova container'ı kaldırıldı.

Uygulanmış V1–V14 migration'ları değiştirilmedi. Mevcut bir veritabanında ilk açılışta V15–V18 otomatik uygulanır; **öncesinde yedek alınmalı** ve `DATA_ENCRYPTION_KEY` ayarlanmış olmalı.

## Geriye uyumluluk ve davranış değişiklikleri

- Yerel `.env` güncellenmeden backend ve BFF açılmaz (bilinçli). Gerekli değişkenler "Kullanıcının yapması gerekenler" bölümünde.
- Varsayılan profil `prod`; yerelde `SPRING_PROFILES_ACTIVE=dev` gerekir.
- API: kayıt talebi şifre almıyor, doğrulama şifre alıyor; `social-link` bilet alıyor; refresh yanıtı yeni refresh token içeriyor; yeni hata kodları `CSRF_ORIGIN_INVALID`, `INVALID_LINK_TICKET`, `IDEMPOTENCY_KEY_REUSED`, `STUDENT_TC_CONFLICT`. Bu uçları yalnızca bu repodaki BFF kullanıyor ve birlikte güncellendi. `docs/API.md` güncellendi.
- Canlı yoklama yalnızca başlamış seferde; yeni şifreler en az 10 karakter.
- Şifre değişikliği, rol değişikliği, pasifleştirme ve öğrenci hesap bağının kaldırılması açık oturumları hemen kapatır.

## Son diff incelemesi

- PR kapsamı (stage edildi, commit yok): 147 dosya, 5029 ekleme, 470 silme (42 yeni, 105 değişmiş). Önceki 144 dosyalık yamaya ek olarak: `frontend/e2e/s3-student-account.spec.js` (D-5), `frontend/src/app/(protected)/layout.jsx` (S-3) ve `docs/SECURITY_AUDIT_REPORT.md` (Rapor 1). `pom.xml` ve `package.json` değişmedi. Gözden geçirilen başlıklar: sır sızıntısı, ilgisiz değişiklik, geriye uyumluluk, eksik test.
- Sır: Gerçek sır, token, çerez veya gerçek e-posta yok. `application-test.yml`'ye yalnızca testlere özel rastgele bir `DATA_ENCRYPTION_KEY` eklendi (mevcut test `JWT_SECRET` deseniyle aynı; production'da kullanılmaz). Örnek dosyalarda yalnızca reddedilen `REPLACE_WITH_…` yer tutucuları var. `LogMasking` yorumundaki adres kurgusal örnektir.
- İlgisiz değişiklik: Yok. `package-lock.json`'da yalnızca `cross-spawn` girdisi değişti. Kapsam dışı: izlenmeyen `docs/design/parent-landing-prototype/` klasörü (dokunulmadı). `.env`, `.env.local`, `.e2e/`, `target/`, `.next*`, `node_modules` ve E2E seed dosyaları `.gitignore` ile dışlanıyor (`git check-ignore` ile doğrulandı).
- Geriye uyumluluk: Bölüm "Geriye uyumluluk ve davranış değişiklikleri"nde listelendi. En önemlisi yerel `.env` güncellemesi ve V15–V18 migration'ları öncesi yedek.
- Eksik test ve önbellek: E2E `s3-student-account.spec.js` D-5 davranışına (bağ kaldırılınca oturumun hemen düşmesi) göre güncellenmemişti; Windows E2E koşusunda yakalandı ve düzeltildi. S-3 ölçümünde oturumlu sayfaların statik önbelleklendiği görüldü ve düzeltildi.

## Kullanıcının yapması gerekenler (yerel `.env`)

1. Kök `.env` içinde yeni, rastgele değerler üretin (`docs/SECURITY.md` "Sırları üretme ve döndürme"):
   - `JWT_SECRET` (Base64, ≥32 bayt) — eskisi düz metin veya örnek değerse zorunlu.
   - `DATA_ENCRYPTION_KEY` (yeni; Base64, ≥32 bayt) — ayrıca güvenli bir yerde yedekleyin.
   - `INTERNAL_SERVICE_KEY` (≥32 karakter) — `frontend/.env.local` içine de **aynı** değer.
   - `BFF_COOKIE_SECRET` (≥32 karakter) — `frontend/.env.local` ile aynı.
   - `POSTGRES_PASSWORD` ve `DB_PASSWORD` — eski örnek değer (`change-me-…`) artık reddedilir; önce veritabanında `\password` ile değiştirin.
   - `BOOTSTRAP_ADMIN_PASSWORD` — örnek değer olmamalı, en az 10 karakter.
2. `SPRING_PROFILES_ACTIVE=dev` satırının durduğundan emin olun.
3. İsteğe bağlı yeni değişkenler: `SERVER_ADDRESS`, `TRUSTED_PROXY_HOPS`, `HTTPS_ONLY`, `BFF_ALLOWED_ORIGINS`.
4. Örnek `JWT_SECRET` bir ortamda kullanıldıysa oturum iptal ve hesap inceleme adımlarını uygulayın.
5. Mevcut geliştirme veritabanını yükseltmeden önce yedek alın.
