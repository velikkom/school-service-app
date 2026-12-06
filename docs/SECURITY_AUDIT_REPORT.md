# School Service Platform — Güvenlik Denetim Raporu

> Tarih: 2026-12-01 · Yöntem: kaynak kod + yapılandırma incelemesi, mevcut test paketleri ve izole yerel ortamda sentetik verilerle savunma amaçlı doğrulama.
> Bu rapor tek teslim dosyasıdır; uygulama kodu, migration'lar ve yapılandırmada değişiklik yapılmamıştır. Commit, push veya deploy yapılmamıştır.
> Tüm kanıtlar maskelenmiştir: şifre, JWT, çerez değeri, reset/doğrulama token'ı, bağlantı dizesi ve kişisel veri (T.C. no dahil) bu rapora yazılmamıştır.

---

## 1. Yönetici özeti

| Alan | Değer |
|---|---|
| Repository | `velikkom/school-service-app` |
| Branch | `main` |
| Commit SHA | `8a8d399db8f71f8a046a227eaada561e25131bb9` |
| Çalışma ağacı (başlangıç) | Temiz (`git status --porcelain` boş). İnceleme sonunda tek değişiklik bu dosyadır. |
| Backend test ortamı | Spring profili `test` (`application-test.yml`) + Testcontainers ile geçici PostgreSQL 16.4 (singleton container). |
| Doğrulama probları | Repo dışındaki izole kopyada (`git archive HEAD`) geçici JUnit probları; aynı test profili ve geçici test DB'si. Problar repoya eklenmedi. |
| Uçtan uca (BFF) ortam | Yerel, loopback'e bağlı geçici PostgreSQL container + backend jar (varsayılan profil) + Next.js prod build (`next start`). Tüm sırlar rastgele üretildi, kullanıcılar sentetik. Ortam inceleme sonunda kaldırıldı. |
| Kapsam dışı | Canlı servisler, üretim veritabanı, gerçek kullanıcı verisi. |

**Doğrulanmış açık sayısı (yalnızca "Doğrulandı" durumundakiler):**

| Kritik | Yüksek | Orta | Düşük | Toplam |
|:-:|:-:|:-:|:-:|:-:|
| **1** | **3** | **5** | **9** | **18** |

Şüpheli: 3 · Doğrulanamadı: 5 (toplamlara dahil değildir, bkz. Bölüm 6).

**En önemli riskler**

1. **K-1** — `.env.example`'daki örnek `JWT_SECRET` değeri değiştirilmeden kullanılırsa uygulama açılışta reddetmiyor; bu herkese açık değerle imzalanmış sahte bir token ile ADMIN uçlarına erişildi (prob ile doğrulandı).
2. **Y-1** — Kayıt talebi e-posta doğrulaması beklerken aynı e-postayla yeniden talep gönderen herkes şifreyi üzerine yazabiliyor; kurban doğrulama linkine tıklayıp admin onayladığında hesap saldırganın şifresiyle açılıyor (pre-account hijacking).
3. **Y-2** — Oran sınırlama anahtarı pratikte yalnızca e-postaya bağlı: herhangi biri, herhangi bir kullanıcıyı 15 dakika boyunca kilitleyebiliyor; doğrudan backend'e erişen biri ise `X-Forwarded-For` ile sınırı tamamen atlatabiliyor.
4. **Y-3** — Atanmış bir şoför/hostes, kendi seferine bağlı olmayan (başka güzergâhtaki) bir öğrenci için biniş/iniş/gelmedi kaydı oluşturabiliyor, hatta tamamlanmış sefere; ardından o öğrencinin yoklama kayıtlarını okuyabiliyor.

Genel değerlendirme: Nesne seviyesinde yetkilendirme (öğrenci/veli/sefer/takip/finans kapsamları) büyük ölçüde sağlam ve mevcut testlerle kapsanıyor. JWT filtresi her istekte kullanıcıyı DB'den yüklediği için rol düşürme ve pasifleştirme anında etkili. Tüm sorgular parametreli; HTML belge üretiminde kaçış uygulanıyor; CORS allowlist ile çalışıyor; Actuator yalnızca `health` açıyor. Sorunlar ağırlıkla **gizli değer doğrulaması, kayıt akışı, oran sınırlama tasarımı, yoklama iş kuralı ve BFF sertleştirmesi** etrafında toplanıyor.

---

## 2. Bulgu tablosu

| ID | Risk | Başlık | Alan | Gerekli erişim | Kısa etki |
|---|---|---|---|---|---|
| K-1 | Kritik | Örnek/zayıf `JWT_SECRET` açılışta reddedilmiyor | Kimlik doğrulama / yapılandırma | Yok (yanlış yapılandırılmış kurulumda) | Herhangi bir kullanıcı, ADMIN dahil, taklit edilebilir |
| Y-1 | Yüksek | Doğrulama bekleyen kayıt talebinin şifresi üzerine yazılabiliyor | Kayıt / hesap ele geçirme | Yok (kurbanın e-postasını bilmek yeterli) | Onaylanan hesap saldırganın şifresiyle açılır |
| Y-2 | Yüksek | Oran sınırlama tasarımı: hedefli kilitleme ve XFF ile atlatma | Kimlik doğrulama / DoS / brute force | Yok | Her kullanıcı kilitlenebilir; doğrudan backend erişiminde sınırsız deneme |
| Y-3 | Yüksek | Yoklama kaydında güzergâh/roster ve sefer durumu kontrolü yok | İş kuralı / nesne yetkisi | DRIVER/HOSTESS (herhangi bir sefere atanmış) | Başka güzergâhtaki çocuk için sahte biniş/iniş; o çocuğun yoklamasını okuma |
| O-1 | Orta | BFF login uçlarında CSRF/Origin kontrolü yok (login CSRF) | BFF / oturum | Yok (kurbanı sayfaya çekmek) | Kurban saldırganın hesabına oturum açtırılabilir |
| O-2 | Orta | `BFF_COOKIE_SECRET` için sabit, herkese açık geri dönüş değeri | BFF / CSRF / OAuth state | Yok (yanlış yapılandırmada) | CSRF token'ı ve OAuth state imzası taklit edilebilir |
| O-3 | Orta | Backend `social-link` sağlayıcı kimliğini istek gövdesinden alıyor | Kimlik doğrulama / hesap bağlama | Oturum açmış herhangi bir kullanıcı + doğrudan backend erişimi | Kurbanın Google girişi saldırganın hesabına düşer |
| O-4 | Orta | Varsayılan profil `dev`, Swagger herkese açık, Compose portları 0.0.0.0 | Yapılandırma | Ağ erişimi | API yüzeyinin tamamı ifşa; DB portu dışa açık |
| O-5 | Orta | Güvenlik başlıkları yok; BFF backend'in `no-store`/`DENY`/`nosniff` başlıklarını siliyor | BFF / tarayıcı güvenliği | Yok | Clickjacking, kişisel verili yanıtların önbelleğe alınması |
| D-1 | Düşük | T.C. no varlık sorgulama kâhini (409 mesajı) | Kişisel veri | ADMIN/PARENT (kayıt akışı) | Bir T.C. no'nun sistemde kayıtlı olup olmadığı öğrenilir |
| D-2 | Düşük | Birçok PATCH/PUT ucunda `@Valid` eksik | Girdi doğrulama | ADMIN | Biçim kuralları (ör. T.C. no deseni) atlanır |
| D-3 | Düşük | Şifre politikası yalnızca en az 8 karakter | Kimlik doğrulama | Yok | Zayıf şifreler kabul edilir |
| D-4 | Düşük | Login yanıt süresinden e-posta varlığı anlaşılıyor | Kullanıcı sayımı | Yok | Kayıtlı e-postalar tespit edilir |
| D-5 | Düşük | Çıkış/şifre değişikliği sonrası access token süresi dolana kadar geçerli; refresh rotasyonu yok | Oturum | Çalınmış token | 15 dakikalık pencere; refresh token yeniden kullanılabilir |
| D-6 | Düşük | Veri bütünlüğü hatasında tam T.C. no log'a yazılıyor | Kişisel veri / loglama | ADMIN eylemi | Log erişimi olanlar T.C. no görür (SECURITY.md'ye aykırı) |
| D-7 | Düşük | T.C. no ve sağlık notu DB'de düz metin | Kişisel veri | DB/yedek erişimi | DB sızıntısında hassas veri açıkta |
| D-8 | Düşük | Finansal ve yönetimsel kritik eylemler denetim log'una yazılmıyor | Denetlenebilirlik | ADMIN | Ödeme iptali, rol değişikliği, kayıt onayı izlenemez |
| D-9 | Düşük | Frontend geliştirme bağımlılığında bilinen açık (`cross-spawn` 7.0.6) | Bağımlılık | Geliştirici ortamı | Yalnızca geliştirme/CI araç zincirini etkiler |

---

## 3. Bulgu ayrıntıları

Kısaltmalar: `B = backend/src/main/java/com/okulservisi/backend`, `T = backend/src/test/java/com/okulservisi/backend`, `F = frontend/src`.

### K-1 · Kritik · Örnek/zayıf `JWT_SECRET` açılışta reddedilmiyor — Doğrulandı

- **Dosya:satır:** `.env.example:27` (örnek değer) · `B/auth/security/JwtProperties.java:21` (`MIN_SECRET_BYTES = 32`), `:31-43` (`validate`), `:45-51` (`resolveKeyBytes`: Base64 çözülemezse ham UTF-8 baytlarına düşer). Aynı sınıf sorun: `.env.example:38-39` (bootstrap admin), `:85` (`INTERNAL_SERVICE_KEY`).
- **API:** Tüm kimlik doğrulamalı uçlar (ör. `GET /api/users`).
- **Beklenen:** Repoda yayımlanmış örnek değer veya düşük entropili bir değerle uygulama açılmamalı.
- **Gözlenen:** Örnek değer Base64 olarak çözülemiyor, UTF-8 olarak 51 bayt tutuyor ve 32 bayt kontrolünü geçiyor. Uygulama bu değerle açıldı; aynı değerle dışarıda imzalanan ve yalnızca admin kullanıcı id'sini içeren bir token `GET /api/users` için **200** aldı (token içindeki rol iddiası `PARENT` olmasına rağmen, çünkü filtre rolü DB'den okuyor).
- **Maskeli kanıt:** `PROBE K1 context started with placeholder secret; forged token -> GET /api/users status=200` (token değeri yazılmadı).
- **Kök neden:** Uzunluk kontrolü entropi veya bilinen-değer kontrolü değil; `.env.example` değeri geçerli bir anahtar gibi kabul ediliyor.
- **Risk gerekçesi:** Ön koşul (örnek dosyanın değiştirilmeden kopyalanması) gerçekleştiğinde kimlik doğrulama olmadan tam yönetici yetkisi elde edilir. Değer herkese açık bir repoda yayımlandığından istismar karmaşıklığı sıfırdır. Kopyala-çalıştır kurulum yaygın olduğundan Kritik.
- **Düzeltme:** `JwtProperties.validate` içinde (a) `.env.example`'daki değeri ve `REPLACE_`/`change-me` gibi kalıpları reddet, (b) yalnızca Base64 kabul edip çözülmüş uzunluğu ≥ 32 bayt iste, (c) prod profilinde aynı kontrolü `INTERNAL_SERVICE_KEY`, `BOOTSTRAP_ADMIN_PASSWORD` ve `DB_PASSWORD` için uygula.
- **Kabul kriteri:** `app.jwt.secret` örnek değere ayarlandığında uygulama bağlamı açılışta hata vererek başlamaz (K-1 probu tersine çevrilerek: bağlam başlatma hatası beklenir); rastgele 32+ baytlık Base64 değerle mevcut 300 test geçer.

### Y-1 · Yüksek · Doğrulama bekleyen kayıt talebinin şifresi üzerine yazılabiliyor — Doğrulandı

- **Dosya:satır:** `B/auth/service/impl/RegistrationRequestServiceImpl.java:53-54` (`RESETTABLE_STATUSES` = `PENDING_EMAIL_VERIFICATION`, `REJECTED`), `:85-106` (mevcut satır sıfırlanır; `:93` şifre hash'i üzerine yazılır; `:104` eski linkler geçersiz kılınır; `:106` yeni link gönderilir), `:182` (onayda talepteki hash kullanıcıya kopyalanır).
- **API:** `POST /api/auth/register-requests` → `POST /api/auth/register-requests/verify-email` → `POST /api/registration-requests/{id}/approve`.
- **Beklenen:** Doğrulanmamış bir talebe ikinci bir istek, ilk sahibinin belirlediği şifreyi değiştirmemeli.
- **Gözlenen (sentetik akış):** Kurban talep oluşturdu; saldırgan aynı e-postayla farklı şifreyle talep gönderdi (**202**). Kurbanın ilk linki **401** (geçersiz). Kurban e-postasına gelen son linke tıkladı (**204**), admin onayladı (**200**). Kurbanın kendi şifresiyle giriş **401**, saldırganın şifresiyle giriş **200**.
- **Maskeli kanıt:** `PROBE Y1 attacker request status=202` · `PROBE Y1 victim's first link status=401` · `PROBE Y1 victim clicks latest link status=204` · `PROBE Y1 admin approve status=200` · `PROBE Y1 victim own password login=401 attacker password login=200`. Mevcut test `T/auth/RegistrationRequestControllerTest.java:431` (`createRequest_calledTwiceWithSameEmail_resetsSameRowInsteadOfCreatingNew`) bu davranışı beklenen olarak sabitliyor.
- **Kök neden:** "Aynı e-postaya yeni satır açma" kuralı (SECURITY.md) şifre dahil tüm alanların sıfırlanmasıyla uygulanmış; e-postaya gelen link, linki tetikleyen kişinin şifresini doğruluyor.
- **Risk gerekçesi:** Kimlik doğrulama gerektirmez, yalnızca kurbanın e-postasını ve kayıt zamanlamasını bilmek yeterli. Sonuç, onaylandıktan sonra çocuk bilgilerini görebilen veli hesabının ele geçirilmesidir. Kurbanın son linke tıklaması ve admin onayı gerektiği için Kritik değil, Yüksek.
- **Düzeltme:** `PENDING_EMAIL_VERIFICATION` durumundaki talepte şifreyi değiştirme; yalnızca mevcut talebe yeni link gönder (oran sınırlı). Alternatif: şifreyi kayıtta değil, e-posta doğrulandıktan sonra linkle belirlet.
- **Kabul kriteri:** Y-1 senaryosunda ikinci istek sonrası kurbanın kendi şifresiyle girişi 200, saldırganın şifresi 401 döner; mevcut test yeni davranışa göre güncellenir.

### Y-2 · Yüksek · Oran sınırlama tasarımı: hedefli kilitleme ve XFF ile atlatma — Doğrulandı

- **Dosya:satır:** `B/auth/service/RateLimiterService.java:27` (sınırsız `ConcurrentHashMap`), `:30-44` (anahtar `ip|email`, 5 deneme/15 dk), `B/auth/controller/AuthController.java:115-121` (`clientIp` istemci kontrollü `X-Forwarded-For` başlığına güveniyor), `B/auth/service/impl/AuthServiceImpl.java:51`, `B/auth/service/impl/PasswordManagementServiceImpl.java:64`, `B/auth/service/impl/RegistrationRequestServiceImpl.java:75` (login, şifremi unuttum ve kayıt aynı anahtar alanını paylaşıyor), `PasswordManagementServiceImpl.java:84` ve `RegistrationRequestServiceImpl.java:112` (token için `String.hashCode()` anahtarı), `F/lib/auth/proxyHandler.js:96-108` (BFF istemci IP'sini iletmiyor).
- **API:** `POST /api/auth/login`, `/forgot-password`, `/register-requests`, `/reset-password`, `/register-requests/verify-email` (BFF üzerinden aynı yollar).
- **Beklenen:** Saldırgan başka bir kullanıcıyı kilitleyememeli; deneme sınırı istemci başlığıyla atlatılamamalı.
- **Gözlenen:**
  - Doğrudan backend: saldırganın 5 yanlış denemesinden sonra kurbanın **doğru** girişi **429**.
  - 5 `forgot-password` isteği sonrası kurbanın girişi **429** (anahtar paylaşımı).
  - Her denemede farklı `X-Forwarded-For` ile 20 yanlış denemede **0** adet 429 (atlatma).
  - BFF üzerinden 5 farklı istemci XFF değeriyle 5 yanlış deneme sonrası kurbanın doğru girişi **429**: BFF IP iletmediği için tüm kullanıcılar tek IP (BFF) arkasında görünüyor, anahtar fiilen yalnızca e-posta.
- **Maskeli kanıt:** `PROBE Y2a victim correct-password login after 5 attacker failures=429` · `PROBE Y2b login after 5 forgot-password requests=429` · `PROBE Y2c 20 wrong attempts with rotating XFF -> 429 count=0` · `BFF B7 victimCorrectLogin=429`.
- **Kök neden:** İstemci IP'si güvenilmeyen başlıktan alınıyor, BFF arkasında ise IP bilgisi kayboluyor; kilit kullanıcı hesabına bağlı ve farklı uçlar aynı sayacı tüketiyor; bellek içi harita sınırsız büyüyor.
- **Risk gerekçesi:** Kimlik doğrulama gerektirmeden herhangi bir hesap (adminler dahil) sürekli kilitlenebilir (erişilebilirlik); doğrudan backend erişimi olan saldırgan için brute-force koruması tamamen devre dışı. İki etkinin birleşimi ve sıfır ön koşul nedeniyle Yüksek.
- **Düzeltme:** (1) BFF gerçek istemci IP'sini, yalnızca güvenilen bir başlıkta ve backend'in tanıdığı bir sırla iletsin; backend `X-Forwarded-For`'u yalnızca güvenilen proxy'den kabul etsin (`server.forward-headers-strategy` + bilinen proxy listesi). (2) Sayaçları uç bazında ayır. (3) Hesap kilidi yerine IP bazlı sınır + hesap bazlı artan gecikme/CAPTCHA. (4) Token anahtarlarında `hashCode` yerine SHA-256. (5) Haritayı boyut sınırlı/TTL'li bir yapıya (ör. Caffeine) taşı.
- **Kabul kriteri:** Y2a/Y2b/B7 senaryolarında kurbanın doğru girişi 200 döner; Y2c senaryosunda farklı XFF değerleri 6. denemede 429 alır; mevcut `login_exceedingAttemptLimit_returns429` testi geçmeye devam eder.

### Y-3 · Yüksek · Yoklama kaydında roster ve sefer durumu kontrolü yok — Doğrulandı

- **Dosya:satır:** `B/attendance/service/impl/AttendanceEventServiceImpl.java:65-74` (`recordBoarding`), `:78-88` (`recordDropoff`), `:92-101` (`recordAbsence`): yalnızca `tripAccessGuard.assertStaffAssigned` ile personelin sefere atandığı kontrol ediliyor; öğrencinin sefer güzergâhına kayıtlı olup olmadığı ve seferin durumu kontrol edilmiyor. `:226-229` öğrenci yalnızca id ile yükleniyor. Karşılaştırma: `TripAbsenceNoticeServiceImpl.java:65`, `:136-139` (`assertOnRoster`) aynı kontrolü uyguluyor.
- **API:** `POST /api/trips/{tripId}/attendance-events/boardings|dropoffs|absences`, ardından `GET /api/students/{studentId}/attendance`.
- **Beklenen:** Yalnızca seferin roster'ındaki öğrenciler için ve yalnızca devam eden (`IN_PROGRESS`) seferde kayıt.
- **Gözlenen:** Atanmış şoför, başka güzergâhtaki bir öğrenci için **tamamlanmış** seferde biniş kaydı oluşturdu (**200**). Ardından o öğrencinin yoklamasını okuyabildi (**200**, yanıtta `BOARDING`). Kontrol: atanmamış şoför **404** aldı.
- **Maskeli kanıt:** `PROBE O1 boarding status=200` (roster dışı öğrenci, COMPLETED sefer) · `PROBE O1 driver reads attendance status=200 containsBoarding=true` · `PROBE O1 unassigned driver status=404`. Mevcut test `T/attendance/AttendanceEventControllerTest.java:201` (`boarding_asAssignedDriver_succeeds`) da hiçbir atama olmayan bir öğrenci için kaydı başarılı kabul ediyor.
- **Kök neden:** Sefer yetkisi kontrolü öğrenci–sefer ilişkisi kontrolünün yerine geçmiş; sefer durum makinesi yoklama yazımlarına uygulanmamış.
- **Risk gerekçesi:** Etkilenen veri çocuğun servise binip inmesiydi; sahte kayıt veli bildirimine ve güvenlik takibine yansır. Ayrıca personel kendi kapsamı dışındaki bir öğrencinin kayıtlarına erişim kazanır (yetki yükseltme yolu). Personel hesabı gerektirdiği için Kritik değil; çocuk güvenliği verisinin bütünlüğü nedeniyle Yüksek.
- **Düzeltme:** Üç metoda da `assertOnRoster(trip, studentId)` ve `assertTripInProgress(trip)` ekle (`TripAbsenceNoticeServiceImpl` ile aynı kural, ortak bir yardımcıda). Roster dışı öğrenciye 404 dön (varlık sızdırmamak için).
- **Kabul kriteri:** Roster dışı öğrenci için kayıt 404; `COMPLETED`/`PLANNED` seferde kayıt 409; roster'daki öğrenci için devam eden seferde 200. `boarding_asAssignedDriver_succeeds` testi öğrenciyi güzergâha atayacak şekilde güncellenir.

### O-1 · Orta · BFF login uçlarında CSRF/Origin kontrolü yok — Doğrulandı (HTTP seviyesinde)

- **Dosya:satır:** `F/app/api/auth/login/route.js:15-31` (gövde içerik tipinden bağımsız ayrıştırılıyor, `isCsrfValid` çağrılmıyor), `:55-64` (çerezler set ediliyor). `isCsrfValid` (`F/lib/auth/csrf.js:41`) şu route'larda da çağrılmıyor: `forgot-password`, `register-requests`, `reset-password`.
- **API:** `POST /api/auth/login` (BFF).
- **Beklenen:** Çapraz kaynaklı form gönderimi oturum açmamalı (Origin/Sec-Fetch-Site kontrolü ve `application/json` zorunluluğu).
- **Gözlenen:** `Origin: https://evil.example` ve `Content-Type: text/plain` ile gönderilen login **200** döndü ve `ssp_at` (HttpOnly, Secure, SameSite=Lax), `ssp_rt` (Path=/api/auth, Strict) ve `ssp_csrf` çerezlerini set etti.
- **Maskeli kanıt:** `B1 status=200 set-cookie names=[ssp_at, ssp_rt, ssp_csrf]` (değerler yazılmadı).
- **Kök neden:** CSRF koruması yalnızca oturumlu proxy isteklerinde uygulanıyor; oturum öncesi uçlar kapsam dışında bırakılmış.
- **Risk gerekçesi:** Kurban saldırganın hesabına oturum açtırılabilir (login CSRF) ve girdiği veriler saldırgan hesabına düşebilir; doğrudan veri sızıntısı yok, kullanıcı etkileşimi gerekir. Orta.
- **Düzeltme:** Tüm oturum öncesi POST route'larında `Origin`/`Sec-Fetch-Site` allowlist kontrolü ve `Content-Type: application/json` zorunluluğu.
- **Kabul kriteri:** Yabancı `Origin` veya `text/plain` gövdeyle login 403 döner ve hiçbir `Set-Cookie` üretmez; aynı kaynaklı JSON login 200 kalır.

### O-2 · Orta · `BFF_COOKIE_SECRET` için sabit geri dönüş değeri — Doğrulandı

- **Dosya:satır:** `F/lib/auth/env.js:17-18` (`BFF_COOKIE_SECRET` tanımsızsa koddaki sabit değere düşer), kullanımı `F/lib/auth/csrf.js:19-21` (CSRF HMAC), `F/lib/auth/oauth.js:13-14` (OAuth state HMAC). `.env.example:96`.
- **API:** Tüm BFF durum değiştiren uçlar; OAuth callback.
- **Beklenen:** Prod build'de sır yoksa uygulama başlamamalı.
- **Gözlenen:** `BFF_COOKIE_SECRET` ayarlanmadan prod build sorunsuz başladı. Repodaki herkese açık geri dönüş değeriyle imzalanmış bir CSRF token'ı CSRF kontrolünden geçti (yanıt **404**, yani kontrol aşıldı ve istek backend'e ulaştı); farklı bir sırla imzalanan kontrol token'ı **403** aldı.
- **Maskeli kanıt:** `B6 forgedWithPublicFallback=404(csrf passed) controlOtherSecret=403`.
- **Kök neden:** Güvenlik açısından kritik sır için "güvensiz ama çalışan" varsayılan.
- **Risk gerekçesi:** Yanlış yapılandırmada CSRF ve OAuth state korumaları anlamsızlaşır; tek başına oturum ele geçirmez, kurbanın çerezinin bilinmesini veya O-1/O-3 ile zincirlenmesini gerektirir. Orta.
- **Düzeltme:** `NODE_ENV=production` iken sır yoksa veya 32 bayttan kısaysa başlatmada hata fırlat; geri dönüşü yalnızca `development`'ta kullan.
- **Kabul kriteri:** `BFF_COOKIE_SECRET` olmadan `next start` başarısız olur; B6 senaryosunda sahte token 403 alır.

### O-3 · Orta · Backend `social-link` sağlayıcı kimliğini istek gövdesinden alıyor — Doğrulandı

- **Dosya:satır:** `B/auth/service/impl/SocialAuthServiceImpl.java:114-134` (`socialLink`: `provider` ve `providerUserId` doğrudan gövdeden), `:73-76` (`socialLogin` aynı çifti arıyor), `B/auth/controller/AuthController.java:108-113`.
- **API:** `POST /api/auth/social-link`, `POST /api/auth/social-login`.
- **Beklenen:** Bağlanan kimlik yalnızca sağlayıcıdan doğrulanmış bir token/kod ile kanıtlanmalı.
- **Gözlenen:** Oturum açmış saldırgan, kurbanın sağlayıcı kimliğini gövdeye yazarak kendi hesabına bağladı (**204**). Kurbanın daha sonraki Google girişi saldırganın hesabında oturum açtı (`AUTHENTICATED`, saldırgan kullanıcı).
- **Maskeli kanıt:** `PROBE O4 social-link with arbitrary providerUserId status=204` · `PROBE O4 victim google login status=AUTHENTICATED landedInAttackerAccount=true`. Mevcut test `socialLink_newIdentity_bindsToAuthenticatedUser` bağlamanın gövdeyle yapılabildiğini doğruluyor.
- **Kök neden:** Doğrulama BFF'nin OAuth akışına (ve `INTERNAL_SERVICE_KEY`'e) emanet edilmiş, backend ucu bağımsız olarak güvenli değil.
- **Risk gerekçesi:** Doğrudan backend erişimi (O-4: dışa açık port/dev profili) veya internal key'in sızması gerekir; normal BFF akışında sağlayıcı kimliği BFF tarafından elde ediliyor. Etki hesap karışıklığı ve kurbanın verilerinin saldırgan hesabına düşmesi. Orta.
- **Düzeltme:** `social-link` ve `social-login` uçlarını yalnızca `INTERNAL_SERVICE_KEY` ile imzalı BFF çağrılarına aç veya backend'de sağlayıcının ID token'ını doğrula; sağlayıcı kimliğini istemciden alma.
- **Kabul kriteri:** BFF imzası olmadan doğrudan backend `social-link` çağrısı 401/403 döner; O4 senaryosunda kurbanın girişi kendi hesabına düşer.

### O-4 · Orta · Varsayılan `dev` profili, herkese açık Swagger, dışa açık Compose portları — Doğrulandı

- **Dosya:satır:** `backend/src/main/resources/application.yml:5` (`SPRING_PROFILES_ACTIVE` yoksa `dev`), `:9` (DB şifresi varsayılanı), `:59-62` (`SWAGGER_ENABLED` varsayılanı `true`), `B/auth/security/SecurityConfig.java:64-67` (`/v3/api-docs/**`, `/swagger-ui/**` permitAll), `compose.yaml:11` (Postgres şifre varsayılanı), `:12-13` ve `:26-28` (portlar host adresi belirtilmeden, yani 0.0.0.0'a bağlı). `application-prod.yml` Swagger'ı kapatıyor, ancak profil ayarlanmazsa devreye girmiyor.
- **API:** `GET /v3/api-docs`, `GET /swagger-ui/index.html`.
- **Beklenen:** Profil belirtilmeden başlatma prod-güvenli olmalı veya başarısız olmalı.
- **Gözlenen:** Profil verilmeden başlatılan jar `dev` profiliyle açıldı; `/v3/api-docs` ve `/swagger-ui/index.html` kimlik doğrulamasız **200**. `actuator/env` 401 (iyi).
- **Maskeli kanıt:** `B8 profile=dev api-docs=200 swagger-ui=200 actuator/env=401 health=503`.
- **Kök neden:** Güvensiz varsayılanlar (fail-open).
- **Risk gerekçesi:** Tek başına veri sızdırmaz ama tüm API yüzeyini ve O-3 gibi doğrudan backend saldırılarını kolaylaştırır; DB portunun dışa açılması varsayılan şifreyle birleşince ciddi olur. Ön koşul yanlış dağıtım olduğu için Orta.
- **Düzeltme:** Varsayılan profili kaldır (profil yoksa başlama) veya `prod` yap; `SWAGGER_ENABLED` varsayılanı `false`; Compose portlarını `127.0.0.1:` ile bağla; varsayılan şifreleri kaldır (`${POSTGRES_PASSWORD:?}`).
- **Kabul kriteri:** Profil olmadan başlatma ya başarısız olur ya da `/v3/api-docs` 401/404 döner; `docker compose config` çıktısında portlar `127.0.0.1`'e bağlıdır.

### O-5 · Orta · Güvenlik başlıkları yok; BFF önbellek ve güvenlik başlıklarını siliyor — Doğrulandı

- **Dosya:satır:** `frontend/next.config.mjs:1-15` (`headers()` tanımı yok), `F/lib/auth/proxyHandler.js:118-128` (`passthrough` yalnızca `content-type` ve `content-disposition` kopyalıyor), `F/lib/http/document.js:28-30` (belge HTML'i aynı origin'de blob olarak açılıyor; CSP olmadığı için bir kaçış hatası doğrudan oturum bağlamında çalışır).
- **API:** BFF `/api/**` proxy yanıtları, `/api/auth/me`, tüm sayfalar.
- **Beklenen:** Kişisel veri içeren yanıtlarda `Cache-Control: no-store`; sayfalarda CSP, HSTS, `X-Frame-Options`/`frame-ancestors`, `nosniff`, `Referrer-Policy`.
- **Gözlenen:** Login, `/api/auth/me`, `/api/users` ve sayfa yanıtlarında bu başlıkların hiçbiri yok. Backend `no-cache, no-store`, `X-Frame-Options: DENY` ve `nosniff` gönderiyor, BFF bunları siliyor ve kendi `Cache-Control`'ünü eklemiyor.
- **Maskeli kanıt:** `B4/B5 bff:/api/users cache-control=<yok> xfo=<yok> csp=<yok> | backend:/api/users cache-control="no-cache, no-store, ..." xfo=DENY nosniff=yes`.
- **Kök neden:** Güvenlik başlıkları backend'de var, ancak tarayıcının gördüğü katman BFF.
- **Risk gerekçesi:** Paylaşılan cihaz/proxy önbelleğinde veli ve çocuk verisi kalabilir, clickjacking mümkün; doğrudan istismar başka bir koşul gerektirir. Orta.
- **Düzeltme:** `next.config.mjs` içinde `headers()` ile CSP (nonce'lı), HSTS, `frame-ancestors 'none'`, `nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`; `passthrough` içinde `Cache-Control: no-store` ekle.
- **Kabul kriteri:** B4/B5 kontrolünde tüm BFF `/api/**` yanıtlarında `no-store`, tüm sayfalarda CSP ve `frame-ancestors` başlığı bulunur.

### D-1 · Düşük · T.C. no varlık kâhini — Doğrulandı

- **Dosya:satır:** `B/enrollment/service/impl/EnrollmentServiceImpl.java:77-79`; migration `V4__create_student_parent.sql:15`, `:34` (unique indeksler).
- **API:** `POST /api/enrollments` (ve veli `tcNo` güncellemesi).
- **Beklenen/Gözlenen:** Genel bir hata beklenir; başka öğrenciye ait T.C. no için açıklayıcı **409** dönüyor.
- **Kanıt:** Mevcut test `T/enrollment/EnrollmentControllerTest.java:274` (`create_tcNoAlreadyUsedByAnotherStudent_returns409`).
- **Kök neden/Risk:** Kimlik numarasının sistemde kayıtlı olup olmadığı öğrenilir; kimliği doğrulanmış kullanıcı gerekir ve yalnızca varlık bilgisi sızar. Düşük.
- **Düzeltme:** Çakışmayı kullanıcıya genel bir mesajla (ör. "kayıt incelemeye alındı") dön, admin ekranında ayrıntılandır; uçta oran sınırı.
- **Kabul kriteri:** Mevcut ve mevcut olmayan T.C. no için kullanıcıya dönen yanıt gövdesi ve durum kodu aynıdır.

### D-2 · Düşük · Birçok güncelleme ucunda `@Valid` eksik — Doğrulandı

- **Dosya:satır:** `B/parent/controller/ParentController.java:74` (`ParentUpdateRequest` üzerinde `@Pattern` var ama `@Valid` yok), `B/route/controller/StopController.java:60-61`; kısıt içermeyen güncelleme DTO'ları: `UserController.java:68`, `DriverController.java:74`, `HostessController.java:74`, `RouteController.java:80`, `AssignmentController.java:73`.
- **API:** `PATCH /api/parents/{id}` ve benzerleri.
- **Gözlenen:** `PATCH tcNo=ABC` **200** döndü ve değer kaydedildi.
- **Maskeli kanıt:** `PROBE D2 PATCH tcNo=ABC status=200 storedIsABC=true` (sentetik geçersiz değer).
- **Risk gerekçesi:** ADMIN gerektirir, veri kalitesi ve sonraki işlemlerde beklenmeyen davranış riski. Düşük.
- **Düzeltme:** Tüm `@RequestBody` parametrelerine `@Valid`; güncelleme DTO'larına oluşturma DTO'larındaki kısıtları ekle; bir ArchUnit kuralıyla zorunlu kıl.
- **Kabul kriteri:** `PATCH tcNo=ABC` 400 döner; ArchUnit testi `@RequestBody` olup `@Valid` olmayan parametreyi reddeder.

### D-3 · Düşük · Zayıf şifre politikası — Doğrulandı (kod incelemesi)

- **Dosya:satır:** `B/auth/dto/request/ChangePasswordRequest.java:8`, `ResetPasswordRequest.java:8`, `RegistrationRequestCreateRequest.java:16`, `UserCreateRequest.java:18` (yalnızca `@Size(min = 8)`).
- **Gözlenen:** Üst sınır, karmaşıklık veya sızmış şifre kontrolü yok; BCrypt 72 bayttan sonrasını yok sayar.
- **Risk:** Oran sınırı (Y-2) atlatılırsa brute-force kolaylaşır. Tek başına Düşük.
- **Düzeltme:** En az 10-12 karakter, en çok 72 bayt, bilinen zayıf şifre listesi kontrolü (NIST 800-63B).
- **Kabul kriteri:** `password123` ve 73+ baytlık şifreler 400 döner.

### D-4 · Düşük · Login yanıt süresinden e-posta sayımı — Doğrulandı

- **Dosya:satır:** `B/auth/service/impl/AuthServiceImpl.java:54-57` (kullanıcı yoksa BCrypt çalışmadan hata).
- **Gözlenen:** Ortalama yanıt süresi kayıtlı e-posta için ~347 ms, kayıtsız e-posta için ~9 ms.
- **Maskeli kanıt:** `PROBE D4 avg ms existing=347 missing=9`.
- **Risk:** Mesaj genel olsa da hesap varlığı sızar; oltalama hedeflemesini kolaylaştırır. Düşük.
- **Düzeltme:** Kullanıcı bulunamadığında sabit bir sahte hash ile `passwordEncoder.matches` çalıştır.
- **Kabul kriteri:** İki durum arasındaki ortalama fark tekrarlanan ölçümde 50 ms'nin altında kalır.

### D-5 · Düşük · Çıkış/şifre değişikliği sonrası access token geçerli; refresh rotasyonu yok — Doğrulandı

- **Dosya:satır:** `B/auth/service/impl/AuthServiceImpl.java:69-79` (refresh yeni refresh token üretmiyor), `:83-92` (logout yalnızca refresh token'ı iptal ediyor), `B/auth/security/JwtService.java:46-57` (access token'da `jti`/sürüm yok).
- **Gözlenen:** Logout sonrası eski access token ile `/api/auth/me` **200**; şifre değişikliği sonrası da **200**. Refresh her iki durumda **401** (iyi). Rol düşürülen eski ADMIN token'ı **403**, pasifleştirilen kullanıcı token'ı **401** (iyi).
- **Maskeli kanıt:** `PROBE D5 /me with old access token after logout=200 refresh after logout=401` · `... after password change=200 refresh after password change=401` · `old ADMIN token after demotion to PARENT -> /api/users=403` · `token of deactivated user -> /api/users=401`.
- **Risk:** Çalınan access token en fazla 15 dakika kullanılabilir; çalınan refresh token yeniden kullanım tespiti olmadan süresince geçerli. Düşük.
- **Düzeltme:** Kullanıcıya `tokenVersion` (veya `passwordChangedAt`) ekleyip filtrede `iat` ile karşılaştır; refresh'te rotasyon ve yeniden kullanım tespiti.
- **Kabul kriteri:** Şifre değişikliği ve logout sonrası eski access token 401 alır; kullanılmış refresh token ikinci kez 401 alır ve aile iptal edilir.

### D-6 · Düşük · Tam T.C. no log'a yazılıyor — Doğrulandı

- **Dosya:satır:** `B/common/web/GlobalExceptionHandler.java:77` (veritabanının en özel hata mesajı loglanıyor); `ParentServiceImpl` güncellemede T.C. çakışmasını önceden kontrol etmiyor, bu yüzden PostgreSQL'in `Key (tc_no)=(...)` mesajı log'a düşüyor.
- **Gözlenen:** Çakışan veli T.C. no güncellemesi **409** döndü (yanıtta T.C. yok), ancak sentetik T.C. no log satırında tam olarak göründü.
- **Maskeli kanıt:** `PROBE D6 duplicate parent tcNo PATCH status=409 fullSyntheticTcNoInLog=true responseContainsTc=false` (değer yazılmadı).
- **Risk:** `docs/SECURITY.md` "tam T.C. no loglanmaz" kuralına aykırı; log erişimi olan herkes görür. Düşük.
- **Düzeltme:** Handler'da yalnızca kısıt adını logla; veli güncellemesine `existsByTcNoAndIdNot` ön kontrolü ekle.
- **Kabul kriteri:** D6 senaryosunda yakalanan log çıktısı T.C. no'nun hiçbir kısmını içermez.

### D-7 · Düşük · T.C. no ve sağlık notu düz metin — Doğrulandı (kod incelemesi)

- **Dosya:satır:** `backend/src/main/resources/db/migration/V4__create_student_parent.sql:6`, `:28` (`tc_no`), `V12__create_self_enrollment_fields.sql:8` (`health_note TEXT`).
- **Risk:** Özel nitelikli kişisel veri (sağlık) ve çocuk kimlik numarası, DB/yedek sızıntısında açıkta. Doğrudan erişim gerektirdiği için Düşük.
- **Düzeltme:** Uygulama seviyesinde alan şifreleme (AES-GCM, anahtar KMS/ortamda) ve tekillik için HMAC kör indeks.
- **Kabul kriteri:** DB'de `tc_no` ve `health_note` sütunları düz metin içermez; tekillik testleri geçer.

### D-8 · Düşük · Kritik yönetimsel eylemler denetim log'unda değil — Doğrulandı (kod incelemesi)

- **Dosya:satır:** `AuditLogService` yalnızca yoklama düzeltme onay/red, durak değişikliği onayı ve öğrenci hesabı bağlama/çözme için çağrılıyor. `PaymentServiceImpl` iptal metodu (yaklaşık `:97-104`) iptal edeni kaydetmiyor; V8 ödeme tablosunda `cancelled_by` sütunu yok. Kullanıcı rol değişikliği/pasifleştirme, kayıt onayı ve sözleşme değişiklikleri için denetim kaydı yok.
- **Risk:** İçeriden kötüye kullanım ve hata sonrası inceleme zorlaşır (OWASP A09). Düşük.
- **Düzeltme:** Ödeme oluşturma/iptal, rol/aktiflik değişikliği, kayıt onay/red, sözleşme değişiklikleri için `AuditLogService` çağrısı ve aktör sütunları.
- **Kabul kriteri:** Her eylem sonrası denetim tablosunda aktör, hedef ve eylem türüyle bir kayıt bulunduğunu doğrulayan entegrasyon testleri.

### D-9 · Düşük · `cross-spawn` 7.0.6 (yalnızca geliştirme) — Doğrulandı

- **Dosya:satır:** `frontend/package-lock.json:3711` (eslint üzerinden geçişli).
- **Gözlenen:** `npm audit` bu paketi GHSA-ghv9-86vm-4v8m (ReDoS) ile işaretledi; `npm audit --omit=dev` **0** açık.
- **Risk:** Çalışma zamanında yok; yalnızca geliştirici/CI araçları. Düşük.
- **Düzeltme:** `npm audit fix` veya eslint zincirini güncelle.
- **Kabul kriteri:** `npm audit` 0 açık raporlar.

---

## 4. Rol ve yetki matrisi

Kanıt kodları: **T** = mevcut test (`T/...`), **P** = bu incelemedeki geçici prob, **K** = kod incelemesi, **—** = test edilmedi. Beklenen ve gözlenen farklıysa satır **kalın** işaretlidir.

| Rol | İşlem | Beklenen | Gözlenen | Kanıt |
|---|---|---|---|---|
| ADMIN | Kullanıcı listele/oluştur/güncelle | İzin | İzin | T `user/UserControllerRbacTest` |
| ADMIN | Son aktif admini pasifleştir | 409 | 409 | T `deactivateLastActiveAdmin_returns409` |
| ADMIN | Ödeme oluştur (eşzamanlı, aynı öğrenci) | Biri başarılı, fazla ödeme yok | Biri başarılı | T `create_concurrentPaymentsForSameStudent_onlyOneSucceeds` |
| ADMIN | Sefer doğrudan iptal | İzin | İzin | T `directCancel_onlyAdmin_driverAndHostessGet403_familyNotifiedOnce` |
| ADMIN | Rolü düşürülmüş eski token ile admin ucu | 403 | 403 | P D5 |
| DRIVER | Kullanıcı/öğrenci listesi | 403 | 403 | T `listUsers_asDriver_returns403`, `listStudents_asDriverOrHostess_returns403` |
| DRIVER | Kendi seferlerini listele | Yalnızca kendi | Yalnızca kendi | T `mine_asDriver_returnsOnlyOwnTrips` |
| DRIVER | Başka seferin durumunu değiştir | 404/403 | Reddedildi | T `driverOrHostess_canTransitionOwnTrip_butNotOthersTrip` |
| DRIVER | Roster (atanmış / atanmamış) | 200 / 404 | 200 / 404 | T `roster_asAssignedDriver_succeeds_andUnassignedDriver_returns404` |
| DRIVER | Atanmamış sefere biniş kaydı | 404 | 404 | T `boarding_asUnassignedDriver_returns404`, P O1 kontrol |
| **DRIVER** | **Atanmış sefere roster dışı öğrenci kaydı** | **404** | **200** | **P O1 (Y-3)** |
| **DRIVER** | **Tamamlanmış sefere yoklama kaydı** | **409** | **200** | **P O1 (Y-3)** |
| **DRIVER** | **Roster dışı öğrencinin yoklamasını oku (kayıt sonrası)** | **404** | **200** | **P O1 (Y-3)** |
| DRIVER | Öğrenci yoklaması (kendi seferleri) | Yalnızca kendi sefer kayıtları | Uyumlu | T `getStudentAttendance_asAssignedDriver_seesOnlyOwnTripRecords` |
| DRIVER | Konum gönder (atanmamış sefer) | 404 | 404 | T `recordLocation_asUnassignedDriver_returns404` |
| DRIVER | Durak oluştur (kendi güzergâhında bile) | 403 | 403 | T `createStop_asDriverAssignedToRoute_stillReturns403` |
| DRIVER | Atanmamış güzergâhın duraklarını gör | 404 | 404 | T `listAndGetStops_asDriverNotAssignedToRoute_return404` |
| DRIVER | Güzergâh/atama yönetimi | 403 | 403 | T `createRoute_asDriverOrHostess_returns403`, `assignmentEndpoints_asDriverOrHostess_return403` |
| DRIVER | Finans (tahsilat, alacak, ücretler) | 403 | 403 | T `collections_asNonAdmin_returns403`, `receivables_asNonAdmin_returns403`, `listCharges_asDriverOrHostessOrStudent_returns403` |
| DRIVER | Toplu bildirim | 403 | 403 | T `broadcast_asNonAdmin_returns403` |
| DRIVER | Sefer doğrudan iptal | 403 | 403 | T `directCancel_onlyAdmin_...` |
| HOSTESS | Konum gönder | 403 | 403 | T `recordLocation_asHostess_returns403` |
| HOSTESS | Kendi/başka sefer durum geçişi | Kendi: izin / Başka: red | Uyumlu | T `driverOrHostess_canTransitionOwnTrip_butNotOthersTrip` |
| HOSTESS | Roster dışı öğrenci yoklama kaydı | 404 | Kod yolu DRIVER ile aynı (`assertStaffAssigned`), aynı açık beklenir | K (prob yalnızca DRIVER ile çalıştırıldı) |
| HOSTESS | Kullanıcı/öğrenci listesi, finans | 403 | 403 | T `listUsers_asParentOrHostessOrStudent_returns403`, `listCharges_asDriverOrHostessOrStudent_returns403` |
| PARENT | Öğrenci listesi | Yalnızca aktif bağlı çocuklar | Uyumlu | T `listStudents_asParent_onlyReturnsOwnActiveLinkedChildren` |
| PARENT | Bağlı olmayan çocuğu id ile oku | 404 | 404 | T `getStudentById_asParent_forUnlinkedChild_returns404NotForbidden` |
| PARENT | İlgisiz öğrencinin yoklaması | 404 | 404 | T `getStudentAttendance_asUnrelatedParent_returns404` |
| PARENT | Canlı konum (ilgisiz / ilgili, devam eden sefer) | 404 / 200 | 404 / 200 | T `latest_asUnrelatedParent_returns404_andAsRelatedParent_whenInProgress_succeeds` |
| PARENT | Sefer detayı (kendi çocuğu / başka) | 200 / 404 | 200 / 404 | T `getById_asParentOfAssignedChild_succeeds_andOtherChild_returns404` |
| PARENT | Sözleşme (kendi / başka veli) | 200 / 404 | 200 / 404 | T `contract/ContractControllerTest.getById_asParentOfChild_succeeds_andOtherParent_returns404` |
| PARENT | Ücret listesi | Yalnızca kendi çocukları | Uyumlu | T `listCharges_asParent_scopedToOwnChildrenOnly` |
| PARENT | Finans belgeleri | Yalnızca kendi çocuğu | Uyumlu | T `financeDocuments_parentOwnChildOnly_studentForbidden` |
| PARENT | Devamsızlık bildirimi / düzeltme talebi | Yalnızca kendi çocuğu | Uyumlu | T `absenceNotice_scopeRules`, `parentReview_onlyForOwnChild_andStudentCannotRequest` |
| PARENT | Aktif bağı olmayan atamayı gör | 404 | 404 | T `parentWithoutActiveLink_cannotSeeOrAccessAssignment` |
| PARENT | Başkasının bildirimini okundu yap | 404 | 404 | T `markRead_othersNotification_returns404` |
| PARENT | Yoklama kaydı / admin uçları | 403 | 403 | T `boarding_asParentOrStudent_returns403`, `dailySummary_asNonAdmin_returns403`, `get_asNonAdmin_returns403` |
| STUDENT | Öğrenci listesi / başka öğrenci | Yalnızca kendisi / 404 | Uyumlu | T `listStudents_asStudent_onlyContainsSelf`, `getStudentById_asStudent_forOtherStudent_returns404` |
| STUDENT | Canlı konum (başka / kendi, devam eden) | 404 / 200 | 404 / 200 | T `latest_asUnrelatedStudent_returns404_andAsOwnStudent_whenInProgress_succeeds` |
| STUDENT | Finans belgeleri / ücretler | 403 | 403 | T `financeDocuments_parentOwnChildOnly_studentForbidden`, `listCharges_...` |
| STUDENT | Hesap bağlama işlemleri | 403 | 403 | T `non_admin_roles_get_403_and_nothing_changes` |
| Tüm roller | Pasifleştirilmiş kullanıcının geçerli token'ı | 401 | 401 | T `me_whenUserDeactivatedMidSession_returns401EvenWithStillValidAccessToken`, P D5 |
| **Tüm roller** | **Logout / şifre değişikliği sonrası eski access token** | **401** | **200** | **P D5 (D-5)** |
| **Tüm roller** | **Sosyal hesabı gövdedeki kimlikle bağla (doğrudan backend)** | **Reddet** | **204** | **P O4 (O-3)** |
| Kimliksiz | Swagger / api-docs (varsayılan profil) | 401/404 | **200** | **B8 (O-4)** |
| Kimliksiz | Admin ucu, örnek JWT sırrıyla sahte token | 401 | **200** | **P K1 (K-1)** |
| HOSTESS, STUDENT | Ödeme, sözleşme, kayıt onayı yazma uçları | 403 | — | Test edilmedi (`@AdminOnly` ile K) |
| PARENT, STUDENT | Bildirim tercihleri, profil güncelleme | Yalnızca kendi | — | Test edilmedi |
| Tüm roller | Arayüzde gizlenen kontrollerin API'den çağrılması | API tarafında red | Yukarıdaki API testleri arayüzden bağımsız; Playwright e2e çalıştırılmadı | T (API), e2e — |

Not: Frontend `proxy.js` yalnızca yönlendirme/UX amaçlıdır; tüm yukarıdaki sonuçlar backend API seviyesinde ölçülmüştür.

---

## 5. Test ve kapsam özeti

| Kontrol | Komut / yöntem | Sonuç |
|---|---|---|
| Backend tam test paketi | `./mvnw -B test` (profil `test`, Testcontainers PostgreSQL) | **300 test, 0 hata, 0 başarısız**, BUILD SUCCESS (~4 dk) |
| Frontend birim testleri | `npx vitest run` (izole kopyada `npm ci` sonrası) | **88/88** geçti |
| Geçici güvenlik probları | İzole kopyada `SecurityAuditProbeTest` + `PlaceholderSecretProbeTest` (JUnit, `AbstractIntegrationTest`, sentetik kullanıcılar, e-posta servisi mock) | **11/11** prob beklenen açık davranışı gösterdi (K1, Y1, Y2a-c, O1, O4, D2, D4, D5, D6) |
| BFF + backend uçtan uca | Loopback'e bağlı geçici stack; Python ile HTTP istekleri (B1-B11). Bölüm 3'teki `B*` kanıt satırları bu çıktının değer içermeyen özetidir; `PROBE` satırları JUnit çıktısından birebir alınmıştır. | B1, B4/B5, B6, B7, B8 açık; B3 (CSRF'siz proxy POST → 403), B9 (CORS: yabancı origin 403), B11 (`..%2F` path traversal → 400) olumlu |
| Bağımlılık | `npm audit` / `npm audit --omit=dev`; `pom.xml` çözümlenmiş sürümler | npm: yalnızca dev `cross-spawn`; Maven: advisory DB erişilemedi (bkz. Bölüm 6) |

**Ortam engeli ve etkisi:** Testcontainers 1.20.2 Docker API 1.32 kullanıyor; ortamdaki Docker 29 en az 1.40 istiyor ve testler başlangıçta "client version 1.32 is too old" hatasıyla durdu. Docker daemon `DOCKER_MIN_API_VERSION=1.24` ile yeniden başlatılarak aşıldı (yalnızca ortam, repo değişmedi). Etkisi: doğrulama tamamlandı, ancak Docker 29 kullanan geliştiriciler ve CI aynı hatayı alacak; Testcontainers'ın 1.20.4+ sürümüne yükseltilmesi önerilir.

**Olumlu kontroller (açık bulunamadı):**
- Tüm repository sorguları parametreli; `SortAllowlist` sıralama alanlarını ve sayfa boyutunu (en çok 100) sınırlıyor.
- `B/payment/service/FinanceDocumentService.java:155-171` (`escape`) HTML çıktısında kaçış uyguluyor.
- `safeRedirect.js` açık yönlendirmeye karşı sağlam.
- CORS allowlist ile çalışıyor (B9).
- Actuator yalnızca `health`; `env` 401.
- BCrypt maliyet 12; refresh/reset/doğrulama token'ları 384 bit ve SHA-256 hash olarak saklanıyor.
- JWT filtresi (`JwtAuthenticationFilter.java:44-55`) rolü ve aktifliği her istekte DB'den okuyor; rol düşürme anında etkili.
- Ödemede fazla ödeme kontrolü öğrenci satırına `SELECT ... FOR UPDATE` ile yapılıyor.
- BFF proxy, CSRF başlığı olmadan durum değiştiren isteği 403 ile reddediyor (B3).

---

## 6. Şüpheli ve doğrulanamayan kontroller

Bu maddeler bulgu toplamlarına dahil değildir.

| ID | Durum | Konu | Neden / sonraki adım |
|---|---|---|---|
| S-1 | Şüpheli | Spring Boot 3.3.5 (Framework 6.1.14, Security 6.3.4, Tomcat 10.1.31, Logback 1.5.11, pgjdbc 42.7.4) için yayımlanmış CVE'ler | 3.3.x OSS desteği sona erdi; bu sürümler için bilinen advisory'ler bellekten eşleştirildi. OSV/NVD erişilemediği (proxy 403) için eşleştirme doğrulanamadı. Erişimli bir ortamda `mvn org.owasp:dependency-check-maven:check` veya OSV-Scanner çalıştırılmalı. Yükseltme hedefi: desteklenen Boot 3.5.x. |
| S-2 | Şüpheli | Ödeme `Idempotency-Key`'in başka öğrenci/tutarla yeniden kullanımı | `PaymentServiceImpl` (yaklaşık `:54-93`) anahtar eşleşince isteği karşılaştırmadan mevcut ödemeyi dönüyor. Yalnızca ADMIN; istemci hatasında yanlış onay görülebilir. Prob yazılmadı. Beklenen: farklı gövdeyle aynı anahtar 422/409. |
| S-3 | Şüpheli | `/dashboard` yanıtında `Cache-Control: s-maxage=31536000` | Statik kabuk, kişisel veri içermediği gözlendi; bir CDN arkasında yanlış yapılandırmaya açık. Bilgi amaçlı. |
| U-1 | Doğrulanamadı | Maven bağımlılık advisory taraması | api.osv.dev proxy tarafından engellendi (403). |
| U-2 | Doğrulanamadı | Playwright e2e paketi (`scripts/e2e.ps1`) | PowerShell + tam stack gerektiriyor, çalıştırılmadı. Arayüz akışlarının API yetkisini atlatmadığı yalnızca API testleriyle gösterildi. |
| U-3 | Doğrulanamadı | Login CSRF'nin gerçek tarayıcıda istismarı | HTTP seviyesinde doğrulandı (O-1); tarayıcıda `SameSite=Lax` ve form gönderimiyle uçtan uca denenmedi. |
| U-4 | Doğrulanamadı | Üretim dağıtım yapılandırması (ters proxy, TLS, gerçek `SPRING_PROFILES_ACTIVE`, sır yönetimi) | Repoda yok; K-1, O-2 ve O-4'ün gerçekte ortaya çıkıp çıkmadığı buna bağlı. |
| U-5 | Doğrulanamadı | HOSTESS rolüyle Y-3 senaryosu | Kod yolu DRIVER ile aynı; ayrı prob çalıştırılmadı. |

---

## 7. Düzeltme sırası

| Sıra | Bulgu(lar) | Neden bu sırada / bağımlılık | Regresyon kontrolü |
|---|---|---|---|
| 1 | K-1, O-2 | Açılış doğrulaması; tek başına küçük değişiklik, diğer tüm kontrollerin anlamlı olmasının ön koşulu. | K1 probu tersine: örnek sır ile bağlam açılmaz. B6: sahte CSRF 403. Tam backend paketi + vitest. |
| 2 | O-4 | Varsayılan profil ve port bağlama; doğrudan backend erişimini (O-3, Y-2c) daraltır. | Profil olmadan başlatma testi; `docker compose config`; `/v3/api-docs` 401/404. |
| 3 | Y-1 | Hesap ele geçirme; bağımsız. Mevcut kayıt testi yeni davranışa göre güncellenmeli. | Y1 probu tersine; `RegistrationRequestControllerTest` tamamı. |
| 4 | Y-2 (önce BFF IP iletimi, sonra sınırlayıcı) | Sınırlayıcının IP bazlı çalışabilmesi için gerçek istemci IP'si önce BFF'den güvenli şekilde gelmeli. | Y2a/Y2b/Y2c ve B7 tersine; `login_exceedingAttemptLimit_returns429`. |
| 5 | Y-3 | Bağımsız; `TripAbsenceNoticeServiceImpl.assertOnRoster` yeniden kullanılır. Mevcut biniş testinin fikstürü güncellenmeli. | O1 probu tersine; `AttendanceEventControllerTest`, `AbsenceNoticeAndCorrectionTest`. |
| 6 | O-1 | BFF oturum öncesi route'ları; O-2 düzeltmesinden sonra. | B1 tersine; normal login, şifremi unuttum, kayıt akışları vitest + manuel. |
| 7 | O-3 | O-4 sonrası saldırı yüzeyi zaten daralmış olur; BFF ↔ backend imzalı çağrı tasarımı gerektirir. | O4 probu tersine; sosyal giriş ve bağlama testleri. |
| 8 | O-5 | CSP nonce'u Next.js render'ını etkileyebilir; önce `report-only` ile başlanmalı. | B4/B5; tarayıcıda konsol CSP ihlali olmaması; belge görüntüleme (`document.js`). |
| 9 | S-1 (bağımlılık yükseltmesi) | Ayrı PR; önce advisory taraması (U-1) yapılmalı. Testcontainers'ı 1.20.4+'a yükseltmek Docker 29 engelini de çözer. | Tam backend paketi, e2e. |
| 10 | D-5, D-4, D-3 | Oturum ve kimlik doğrulama iyileştirmeleri; Y-2 ile aynı alanda, onun ardından. | D5 ve D4 probları tersine; `changePassword_invalidatesAllExistingRefreshTokens`. |
| 11 | D-6, D-2, D-1 | Girdi doğrulama ve log hijyeni; D-2'deki `ParentController` `@Valid` eklemesi D-6'daki ön kontrolle birlikte yapılmalı. | D2, D6 probları tersine; `EnrollmentControllerTest:274` yeni yanıta göre. |
| 12 | D-8, D-7 | Şema değişikliği (yeni migration) gerektirir; veri taşıma planıyla. | Denetim kaydı entegrasyon testleri; T.C. tekillik testleri. |
| 13 | D-9 | Bakım. | `npm audit` 0. |

Önerilen kalıcı test: Bu incelemedeki 11 probun "güvenli davranışı bekleyen" sürümleri `backend/src/test/.../security/` altına eklenirse bulguların geri dönmesi CI'da yakalanır.
