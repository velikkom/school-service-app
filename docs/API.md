# API Sözleşmesi (docs/API.md)

> Bu dosya **tek doğruluk kaynağıdır**. Backend bu sözleşmeye göre uygulanır, Frontend bu sözleşmeye göre
> tüketir, Test Agent bu sözleşmeye göre doğrular. Değişiklik gerekiyorsa: ihtiyacı koordinatöre bildir →
> etkilenen taraflar belirlenir → bu dosya güncellenir → ilgili agent'lara görev verilir.

## Genel kurallar

- Base path: `/api`
- Format: JSON, UTF-8. Tarih/saat: ISO-8601. Olay zamanları `Instant` (UTC) olarak taşınır, UI
  `Europe/Istanbul` saatine çevirerek gösterir. İş günü / dönem alanları (`businessDate`, `period`)
  `LocalDate` / `YearMonth` (`yyyy-MM`) olarak taşınır.
- Para: JSON'da **string** olarak taşınır (örn. `"1250.00"`), backend `BigDecimal(precision=12,scale=2)`
  kullanır. Para birimi sabit `TRY`.
- Kimlik doğrulama: Next.js BFF, backend'e `Authorization: Bearer <JWT>` ile istek atar. Tarayıcı backend'i
  **doğrudan** çağırmaz; sadece BFF'in aynı origin proxy yollarını (`/api/...` Next.js tarafında) çağırır.
- Yetkisiz istek: `401 Unauthorized`. Yetkisi olmayan ama kimliği doğrulanmış istek: `403 Forbidden`.
  Bulunamayan/kapsam dışı kaynak: `404 Not Found` (varlığı ifşa etmemek için, kapsam dışı ID'lerde de 404
  döner — 403 değil, "bu ID var ama yetkin yok" bilgisi sızdırılmaz).

### Hata response formatı (RFC 7807 esintili, sabit şema)

```json
{
  "timestamp": "2026-10-15T10:30:00Z",
  "status": 400,
  "error": "VALIDATION_ERROR",
  "message": "Girilen bilgiler geçersiz.",
  "path": "/api/students",
  "fieldErrors": [
    { "field": "tcNo", "message": "T.C. kimlik numarası 11 hane olmalıdır." }
  ]
}
```
- `fieldErrors` sadece validation hatalarında bulunur, yoksa alan hiç dönmez.
- Stack trace, SQL, iç sınıf adı **asla** dönmez.

### Pagination (tüm liste endpoint'lerinde ortak)

Query: `page` (0-based, default 0), `size` (default 20, max 100), `sort` (örn. `sort=lastName,asc` —
sadece her endpoint'in izin verdiği alan adlarıyla, aksi halde `400`).

Response zarfı:
```json
{
  "content": [ ... ],
  "page": 0,
  "size": 20,
  "totalElements": 134,
  "totalPages": 7
}
```

### Enum sözlüğü (seçilmiş)
- `Role`: `ADMIN`, `DRIVER`, `HOSTESS`, `PARENT`, `STUDENT`
- `RouteDirection`: `MORNING`, `AFTERNOON`
- `TripStatus`: `PLANNED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`
- `AttendanceEventType`: `BOARDING`, `DROPOFF`, `ABSENCE`
- `ContractStatus`: `ACTIVE`, `CANCELLED`, `EXPIRED`, `PENDING_APPROVAL`
- `Gender` (öğrenci, opsiyonel): `MALE`, `FEMALE`
- `PaymentMethod`: `CASH`, `BANK_TRANSFER`, `CARD`, `OTHER`
- `PaymentStatus`: `COMPLETED`, `CANCELLED`
- `NotificationChannel`: `IN_APP`, `EMAIL`

### Telefon alanları (2026-12-13)

Tüm `phone` / `parentPhone` alanları Türkiye kuralına uyar: baştaki `0` veya `+90` hariç **10 hane**
(cep ve sabit hat). İstekte boşluk, tire, nokta, parantez ve `0` / `+90` / `0090` öneki kabul edilir;
kural dışı değer `400 VALIDATION_ERROR` döner. Sunucu numarayı `0XXXXXXXXXX` (ör. `05321234567`)
olarak saklar ve döner; boş metin `null` olarak saklanır. Gösterim biçimi istemcide üretilir:
yurt içi `0 532 123 45 67`, uluslararası `+90 532 123 45 67` (bloklar arasında yalnızca boşluk).
`GET /api/parents?q=` telefon aramasında da aynı önek/ayraç temizliği uygulanır.

---

## 1. Auth (`/api/auth`)

| Method | Path | Açıklama | Rol |
|---|---|---|---|
| POST | `/login` | email+şifre ile giriş, access+refresh token döner (BFF bunları HttpOnly cookie'ye yazar) | public |
| POST | `/refresh` | refresh cookie ile yeni access token | authenticated (cookie) |
| POST | `/logout` | mevcut refresh token'ı/oturumu iptal eder | authenticated |
| GET | `/me` | giriş yapan kullanıcının profil+rol bilgisi | authenticated |
| POST | `/change-password` | `currentPassword`, `newPassword` — başarılı olursa diğer tüm oturumlar iptal edilir | authenticated |
| POST | `/forgot-password` | `{ "email": "..." }` — kullanıcı var/yok fark etmeksizin **her zaman** `202 Accepted` | public |
| POST | `/reset-password` | `{ "token": "...", "newPassword": "..." }` — token tek kullanımlık, süreli | public |
| POST | `/register-requests` | `{ firstName, lastName, email }` — kayıt TALEBİ açar (şifre yok, 2026-12 Y-1); açık talep değiştirilmez; doğrudan kullanıcı OLUŞTURMAZ; her zaman `202 Accepted` | public |
| POST | `/register-requests/verify-email` | `{ "token", "password", "passwordConfirm" }` — e-posta doğrulanır ve şifre BURADA belirlenir; token tek kullanımlık/süreli (24 saat); geçersiz token `401`, şifre hatası `400` (token tüketilmez) | public |
| GET | `/social/providers` | Hangi sosyal sağlayıcıların (`GOOGLE`/`FACEBOOK`/`X`) gerçekten yapılandırılmış (env'de client id/secret var) olduğunu döner | public (BFF) |
| GET | `/social/{provider}/start` | OAuth2+PKCE akışını başlatır, sağlayıcıya yönlendirir | public (BFF) |
| GET | `/social/{provider}/callback` | Sağlayıcıdan dönüşü işler → login VEYA yeni kayıt talebi VEYA "mevcut hesaba bağlan" sonucu | public (BFF) |
| POST | `/social-login` | BFF→backend (server-to-server): doğrulanmış sosyal kimlik bilgisiyle login/kayıt-talebi/bağlama kararı. `X-Internal-Service-Key` header'ı ZORUNLU (yoksa/yanlışsa `401` — bkz. SECURITY.md) | internal (bkz. SECURITY.md) |
| POST | `/social-link` | `{ "linkTicket": "..." }` — doğrulanmış OAuth akışının `NEEDS_LINKING` yanıtında verdiği, oturumdaki kullanıcıya bağlı, 10 dk geçerli, tek kullanımlık bilet ile bağlama (2026-12 O-3); geçersiz bilet `400 INVALID_LINK_TICKET` | authenticated |

`POST /login` request: `{ "email": "a@b.com", "password": "...", "rememberMe": false }` (`rememberMe` opsiyonel, varsayılan `false`)
`POST /login` response: `{ "accessToken": "...", "refreshToken": "...", "refreshTokenExpiresAt": "2026-...Z", "user": { "id", "fullName", "email", "role" } }`
(Not: Bu alanlar backend→BFF arasında taşınır; BFF tarayıcıya sadece `Set-Cookie: HttpOnly` ile oturum
kurar, token'ları JSON body olarak tarayıcıya **asla** iletmez. `refreshTokenExpiresAt`, BFF'in
`rememberMe=true` iken çerez `Max-Age`'ini hesaplamak için kullandığı TEK doğruluk kaynağıdır — ayrı
bir sabit DEĞİL. Detay: docs/SECURITY.md "Beni hatırla".)

`POST /refresh` request: `{ "refreshToken": "..." }` → response: `{ "accessToken", "refreshToken", "refreshTokenExpiresAt", "rememberMe" }`
(2026-12 D-5: refresh token her kullanımda DÖNER; mutlak süre ve remember-me tercihi korunur. Aynı token
30 sn içinde tekrar gelirse `refreshToken: null` ile yalnızca yeni access token döner — paralel sekmeler
için; daha sonra tekrar gelirse oturum ailesi iptal edilir ve `401` döner.)
`POST /logout` request: `{ "refreshToken": "..." }` → response: `204 No Content` (o oturumun tüm refresh token'ları ve access token'ları geçersiz olur)

Login/forgot-password/reset-password/register-requests(+verify-email) endpoint'leri **rate limit**'e
tabidir (bkz. SECURITY.md). `register-requests` ve `verify-email` detaylı davranışı (tekrarlı talep
ele alma, mevcut hesap koruması) için bkz. docs/SECURITY.md "Kayıt talebi ve ADMIN onayı"; ADMIN'in
talepleri onaylama/reddetme uç noktaları için bkz. aşağıda §18.

---

## 2. Kullanıcı yönetimi (`/api/users`) — sadece ADMIN

| Method | Path | Açıklama |
|---|---|---|
| GET | `/api/users` | sayfalı liste, filtre: `role`, `isActive`, `q` (ad/email arama), `studentLinked` (Sprint 3, bkz. §3 "Öğrenci hesabı bağı") |
| GET | `/api/users/{id}` | detay |
| POST | `/api/users` | yeni kullanıcı oluştur (ADMIN/DRIVER/HOSTESS/PARENT/STUDENT) — `role` zorunlu, sunucu geçici şifre üretir veya ADMIN belirler, `passwordHash` istemciden alınmaz. **Bilinçli, korunan iki-aşamalı akış** (2026-11-06): bu uç DRIVER/HOSTESS/PARENT için domain profili OLUŞTURMAZ (Veli/Şoför/Hostes formlarındaki "+ Yeni kullanıcı oluştur" iç bileşeni — `UserPicker` — bu ucu SADECE hesap oluşturmak için çağırır, profili DIŞ formun kendi `POST /api/{parents\|drivers\|hostesses}` çağrısı tamamlar; `licenseNo`/`tcNo` gibi alanlar bu iç adımda henüz toplanmamıştır). Bu yüzden bu ucun sözleşmesi DEĞİŞTİRİLMEDİ. "Kullanıcı Yönetimi" ekranının ADMIN'e doğrudan DRIVER/HOSTESS/PARENT oluşturturken bıraktığı profilsiz-kullanıcı boşluğu, aşağıdaki `POST /api/users/{id}/role` ucunun hesap oluşturulduktan HEMEN SONRA aynı rolle (idempotent "ensure") çağrılmasıyla kapatılır — frontend `CreateUserModal` bunu otomatik yapar. |
| PATCH | `/api/users/{id}` | ad/telefon/isActive günceller. **`role` artık bu uçtan KABUL EDİLMEZ** (2026-11-06 — aşağıya bkz.): istekte `role` doluysa `400 BAD_REQUEST` döner. |
| **POST** | **`/api/users/{id}/role`** | **(YENİ, 2026-11-06)** Rol değişikliğini — DRIVER/HOSTESS/PARENT hedefleniyorsa gerekli domain profilinin oluşturulması/yeniden kullanılmasıyla BİRLİKTE — TEK bir veritabanı transaction'ında uygular. Body: `{ role, licenseNo? }`. `licenseNo`: SADECE `role=DRIVER` VE kullanıcının henüz bir Driver profili YOKSA zorunludur (`400` döner). DRIVER/HOSTESS/PARENT hedeflendiğinde: mevcut bir profil varsa (reuse) yeniden kullanılır — DRIVER/HOSTESS için pasifse aktive edilir, mükerrer satır OLUŞTURULMAZ (DB'de `uq_driver_user_id`/`uq_hostess_user_id`/`uq_parent_user_id` kısıtlarıyla da ayrıca korunur); yoksa oluşturulur. Profil adımı HERHANGİ bir sebeple başarısız olursa (örn. eksik `licenseNo`) rol ataması DAHİL **hiçbir değişiklik commit edilmez** (gerçek DB transaction rollback — frontend'in telafi edici bir "geri PATCH" çağrısı yapmasına GEREK YOKTUR ve artık YAPILMAZ). İstek, hedef rol kullanıcının MEVCUT rolüyle AYNI olsa bile profil adımını çalıştırır (idempotent "ensure" semantiği — bkz. yukarıdaki `POST /api/users` notu); son-aktif-ADMIN koruması ve oturum iptali SADECE rol GERÇEKTEN değişiyorsa uygulanır. Aynı kullanıcıya eşzamanlı çağrılar kullanıcı satırı üzerinde `SELECT ... FOR UPDATE` ile serileştirilir (Payment/Student modülleriyle AYNI desen). Geçmiş domain ilişkileri (sefer, ödeme, öğrenci bağlantısı vb.) HİÇBİR ŞEKİLDE silinmez/deaktive edilmez. |
| POST | `/api/users/{id}/deactivate` | pasife al — son aktif ADMIN ise `409` |
| POST | `/api/users/{id}/activate` | aktive et |

Request/response DTO'ları `passwordHash`, `createdAt`, `createdBy` gibi sistem alanlarını içermez/kabul etmez.

**2026-11-06 — rol değişikliği backend'de atomikleştirildi (Sprint 1 inceleme sonrası 3. tur):**
Önceki sürümde frontend "PATCH role → POST profil → hata halinde PATCH eski role" şeklinde bir
telafi (compensating action) dizisi uygulayıp bunu "atomik işlem" olarak adlandırıyordu — bu GERÇEK
veritabanı atomikliği SAĞLAMIYORDU (tarayıcı kapanabilir, ağ kesilebilir, geri alma isteği kendisi
başarısız olabilir; backend doğrudan çağrıldığında frontend kontrolü tamamen atlanırdı). Çözüm:
yukarıdaki `POST /api/users/{id}/role` ucu eklendi, rol+profil mantığı `UserService#changeRole`
içinde TEK bir `@Transactional` metoda taşındı, `PATCH /api/users/{id}` üzerinden rol değiştirme
KAPATILDI (bypass imkânsız hale getirildi). Gerçek PostgreSQL'e karşı entegrasyon testleriyle
kanıtlandı — bkz. docs/TEST_PLAN.md "Sprint 1 — backend atomiklik" ve docs/SPRINT_01_REPORT.md.

---

## 3. Öğrenci (`/api/students`)

- `GET /api/students` (ADMIN: tümü; PARENT: sadece bağlı çocukları; STUDENT: sadece kendisi) — filtre:
  `q`, `routeId`, `isActive`
- `GET /api/students/{id}` — nesne bazlı kontrol
- 2026-12-13 (V20): `POST`/`PATCH` ek opsiyonel adres alanları `city`, `district`, `neighborhood` (≤100),
  `addressLine` (≤300). Adres öğrencinin ev durağıdır (§7); `PATCH` ile adres değişirse öğrencinin bugün ve sonrası
  geçerli ev durağı atamaları yeni adresin durağına taşınır, boşalan eski ev durağı silinir.
- `POST /api/students` (ADMIN) — `fullName`, `birthDate`, `tcNo` (opsiyonel, config ile zorunlu olabilir),
  `schoolId` (opsiyonel — §20'deki `school` listesinden seçilir; geçersiz/yok bir id `400` döner),
  `grade`. 2026-11-04'ten önce bu alan serbest metin `schoolName` idi (ADMIN formu dropdown'a
  GEÇİRİLDİ); backend seçilen okulun adını `schoolName`'e otomatik senkronlar — `schoolName` artık
  istemciden DOĞRUDAN kabul edilmez (sadece `StudentResponse`'da geriye dönük uyum için okunur alan
  olarak kalır).
- `PATCH /api/students/{id}` (ADMIN) — `schoolId` aynı şekilde çalışır; `null`/gönderilmezse mevcut
  okul ataması KORUNUR (diğer PATCH alanlarıyla aynı "null = dokunulmadı" kuralı — bu endpoint'ten
  okul ataması TEMİZLENEMEZ, sadece değiştirilebilir).
- `StudentResponse`'a §19/§20 ile `schoolId` eklendi (nullable — veli öz-kayıt sihirbazından VEYA
  ADMIN'in dropdown'dan okul seçtiği öğrencilerde dolu; hiçbiri olmadıysa `null`).
- `POST /api/students/{id}/deactivate` (ADMIN) — soft deactivate (silme yok)
- 2026-12-20 (V24, Sprint 7): `POST`/`PATCH` ek opsiyonel `latitude`, `longitude` (öğrencinin evinin konumu; ikisi
  birlikte, aralık −90..90 / −180..180, tek gelirse `400`); `PATCH` `clearLocation: true` konumu siler (lat/lng ile
  birlikte gönderilirse `400`). `StudentResponse` + `latitude`, `longitude` (JSON sayı, 6 hane). Konum yazılınca
  öğrencinin konumsuz ev durakları (HOME) bu konumu alır; konumu elle girilmiş duraklara dokunulmaz. Konum
  ADMIN'e açıktır; PARENT/STUDENT yanıtında da kendi kaydı için görünür (zaten kendi adresleri).

### Öğrenci hesabı bağı (Sprint 3 — 2026-11-24)

Öğrencinin kendi giriş hesabı (`role=STUDENT`) ile öğrenci kaydı arasındaki 1-1 bağ (`student.user_id`, V4'teki
`uq_student_user_id` kısmi tekil indeksiyle korunur; yeni migration yok). Hesap mevcut akışla oluşturulur
(`POST /api/users`, `role=STUDENT`), ardından bu uçla bağlanır.

| Method | Path | Açıklama |
|---|---|---|
| PUT | `/api/students/{id}/account` | (ADMIN) Body `{ userId }`. Başarıda `200 StudentResponse` (`userId` dolu). Aynı çift zaten bağlıysa değişiklik yapmadan `200` (güvenli tekrar). |
| DELETE | `/api/students/{id}/account` | (ADMIN) Bağı kaldırır → `200 StudentResponse` (`userId: null`). Bağ yoksa değişiklik yapmadan `200`. Hesap silinmez; hesabın refresh token'ları iptal edilir. |

Kurallar ve hata kodları (gövde her zaman genel hata şemasıdır):
- `userId` eksik → `400 VALIDATION_ERROR`; kullanıcı yok → `400 BAD_REQUEST`; rolü STUDENT değil → `400`;
  hesap pasif → `400`; öğrenci kaydı pasif → `400`; öğrenci yok → `404`.
- Öğrenci başka bir hesaba bağlı → `409 CONFLICT` (var olan bağ sessizce değiştirilmez; önce `DELETE`).
- Hesap başka bir öğrenciye bağlı → `409 CONFLICT`.
- Eşzamanlı istekler kullanıcı → öğrenci sırasıyla `SELECT ... FOR UPDATE` ile serileştirilir; kaybeden taraf
  `409` alır. Tekil indeks ihlali olursa `409 DATA_INTEGRITY_VIOLATION`.
- Bağ kurma/kaldırma `audit_log`'a `STUDENT_ACCOUNT_LINKED` / `STUDENT_ACCOUNT_UNLINKED` olarak yazılır.
- İlgili davranışlar: STUDENT kapsamı (`GET /api/students`, `/daily-service`, `/attendance`, atamalar) her istekte
  bu bağdan türetilir. `POST /api/users/{id}/role`: bağlı bir STUDENT hesabının rolü değiştirilmek istenirse
  `409` (önce bağı kaldırın); aynı role "ensure" çağrısı etkilenmez. `POST /api/users/{id}/deactivate`: bağ
  korunur, hesap giriş yapamaz.
- `GET /api/users` yeni filtre: `studentLinked=true|false` (bir öğrenci kaydına bağlı olan / olmayan hesaplar).
  ADMIN arayüzü bağlanabilir hesapları `role=STUDENT&isActive=true&studentLinked=false` ile listeler.

## 4. Veli (`/api/parents`) ve öğrenci bağlantıları (`/api/parent-student-links`)

- `GET/POST/PATCH /api/parents` (ADMIN); PARENT kendi profilini `GET /api/parents/me`
- `POST /api/parent-student-links` `{ parentId, studentId, relationType }` — aynı çift tekrar edemez (unique),
  ADMIN only
- `GET /api/parent-student-links?studentId=&parentId=` (ADMIN) — en az biri verilmeli; aktif+pasif
  (revoke edilmiş) tüm bağlantıları döner (liste zarfı olmadan düz dizi, filtre zaten dar kapsamlı).
- `POST /api/parent-student-links/{id}/revoke` — ilişkiyi pasife al (silme yok, geçmiş erişim kaydı kalır)

## 5. Araç (`/api/vehicles`)

- CRUD (ADMIN). Plaka normalize+unique. `capacity` zorunlu pozitif tam sayı.
- DRIVER: `GET /api/vehicles/mine` — sadece aktif atandığı araç. Öncelik: en son iptal edilmemiş seferin aracı;
  hiç böyle sefer yoksa (2026-12-13) aktif sabit aracı (ilk, id sırası); ikisi de yoksa `404`.
- **Araç türü ve sabit şoför (2026-12-13):** `VehicleResponse` → `ownershipType` (`COMPANY` | `RENTED_WITH_DRIVER`) ve
  `assignedDriverId` (`null` = atanmamış). Her aracın en fazla bir sabit şoförü vardır. `POST` gövdesinde isteğe bağlı
  `ownershipType` (varsayılan `COMPANY`) ve `assignedDriverId`; `PATCH` gövdesinde `ownershipType`, `assignedDriverId`
  (ata/değiştir) veya `removeAssignedDriver: true` (kaldır) — son ikisi birlikte `400`. Pasif şoför atanamaz (`409`),
  bilinmeyen şoför `404`.
  - `COMPANY` (şirket aracı): sabit şoför isteğe bağlı; bir şirket şoförüne birden çok araç atanabilir. Sefer formunda
    yalnız öneridir; seferde başka şoför seçilebilir.
  - `RENTED_WITH_DRIVER` (şoförüyle kiralık): sabit şoför zorunlu (yoksa `400`); o şoförün başka aracı olamaz ve kiralık
    araca bağlı bir şoför başka araca atanamaz (`409`). Sefer formu şoförü otomatik getirir; şoför gelemezse o sefer
    için başka şoför yazılabilir (sefer API'sinde denetim yok, sabit atama değişmez).

## 6. Şoför / Hostes (`/api/drivers`, `/api/hostesses`)

- CRUD (ADMIN). Her biri bir `User` (role=DRIVER/HOSTESS) ile 1-1 ilişkilidir (`userId` FK, unique).
- `GET /api/drivers/me`, `GET /api/hostesses/me` — kendi mesleki profili.
- **Şoförün sabit araçları (2026-12-13, ADMIN):** `GET /api/drivers/{id}/vehicles` → `VehicleResponse[]` (id sırası);
  `PUT /api/drivers/{id}/vehicles` `{ vehicleIds: number[] }` kümeyi TAMAMEN değiştirir (tek transaction): listede
  olmayan önceki araçların ataması kaldırılır, listede olup başka şoföre atanmış (şirket) aracı bu şoföre devredilir; boş
  liste tüm atamaları kaldırır. Bilinmeyen şoför/araç `404`; pasif şoföre araç `409`; zaten bu şoförde olmayan pasif araç
  `409`; başka şoförün kiralık aracı `409`; şoför kiralık bir araca bağlıysa küme değiştirilemez `409` (araç ekranından
  yönetilir). Yanıt: güncel `VehicleResponse[]`. Aynı `vehicle.assigned_driver_id` kolonunu §5'teki alanlarla paylaşır.

## 7. Güzergâh / Durak (`/api/routes`, `/api/routes/{id}/stops`)

- `Route`: `name`, `direction` (MORNING/AFTERNOON).
- `Stop`: `routeId`, `name`, `sequenceNo` (benzersiz sıra, route içinde unique), `plannedTime`.
- Create/update/delete ADMIN-only (Route VE Stop). `GET` (liste/detay) DRIVER/HOSTESS'e de açık —
  sadece kendi atandığı route'u VE o route'un duraklarını salt-okunur görür (bir route'un "atanmış"
  sayılması: o personelin en az bir `Trip`'inin bu route'u kullanması). Kapsam dışı erişim 404 döner
  (403 değil). (2026-10-24: Stop GET'leri DRIVER/HOSTESS'e açıldı, bkz. değişiklik günlüğü.)
- 2026-12-13 (V20) — **öğrencinin evi kendi durağıdır.** `StopResponse` ek alanlar: `kind` (`HOME` = öğrenci
  adresinden otomatik, `MANUAL` = yöneticinin açtığı ortak durak), `addressText` (HOME durakta okunur adres),
  `students` (`[{ studentId, fullName }]`, yalnız liste uç noktasında dolu: durağın bugün aktif öğrencileri).
  HOME durak §8 atamasıyla oluşur (güzergâhın sonuna, saat = son durak + 5 dk; ilk durakta sabah 07:00 / akşam
  16:00); aynı normalize adresteki öğrenciler (kardeşler) aynı durağı paylaşır; hiçbir atama/talep göstermeyen
  HOME durak silinir. `POST .../stops` her zaman `MANUAL` oluşturur.
- `PUT /api/routes/{id}/stops/order` (ADMIN) `{ stopIds: [...] }` — güzergâhın TÜM durakları yeni sırayla
  1..n numaralanır (eksik/fazla/yabancı id `400`); güncel durak listesi döner.
  2026-12-17: tüm durakların saati varsa saatler sıralanıp yeni sıraya pozisyon pozisyon dağıtılır (ilk durak en
  erken saati alır; sıra değişince saat geriye gitmez). Durak silme ve `POST .../stops/merge` sonrası sıra
  numaraları da boşluksuz 1..n yeniden yazılır. Arayüzdeki "Konuma göre sırala" bu ucu kullanır (ilk durak sabit,
  en kısa yol sırası istemcide hesaplanır).
- 2026-12-16 (V22) — **saatli servis ve durak konumu.**
  - Yön değerleri değişmedi, anlamları: `MORNING` = **Toplama** (ev → okul), `AFTERNOON` = **Dağıtım** (okul → ev);
    arayüz "sabahçı/akşamcı" demez, servisler saatle ayrılır. `Route.targetTime` (`"HH:mm"`, isteğe bağlı; create
    ve PATCH): Toplamada okula varış, Dağıtımda okuldan çıkış saati.
  - `Stop.latitude` / `Stop.longitude` (ondalık derece, ikisi birlikte; −90..90 / −180..180, aksi `400`) ve
    `Stop.note` (≤300, şoföre tarif notu, ör. "Çıtır Ekmek Fırını yanı"). `POST`/`PATCH .../stops` kabul eder;
    PATCH'te `note: ""` notu siler, `clearLocation: true` konumu siler (koordinatla birlikte `400`). Yanıtta
    koordinatlar sayı (double) döner.
  - `POST /api/routes/{id}/stops/merge` (ADMIN) `{ stopIds: [≥2], name, note?, latitude?, longitude? }` —
    "Tek durakta birleştir": aynı apartman/siteden binenlerin durakları tek ortak durağa alınır. İlk id hedef
    olur (sırası ve saati korunur, türü `MANUAL` olur); diğer duraklardaki atamalar hedefe taşınır ve boşalan
    duraklar silinir (veli durak talebinde seçilmiş olan kalır). Konum verilmezse ilk konumlu durağınki
    kullanılır. Yanıt: birleşmiş `StopResponse` (öğrencileriyle). Aynı id tekrarı / tek durak `400`, başka
    güzergâhın durağı `404`.
- 2026-12-17 (V23) — **güzergâhın okulu.** `Route.schoolId` (isteğe bağlı; create ve PATCH; olmayan id `400`;
  PATCH'te `clearSchool: true` bağı kaldırır, `schoolId` ile birlikte `400`). `RouteResponse` ek alanlar:
  `schoolId`, `schoolName`, `schoolLatitude`, `schoolLongitude` (okul yoksa / konumu yoksa `null`). Toplamada
  güzergâh bu okulda biter, Dağıtımda bu okuldan başlar (haritalar ve "Konuma göre sırala" bunu kullanır).

## 8. Öğrenci atamaları (`/api/assignments`)

- `{ studentId, routeId, stopId?, direction, validFrom, validTo? }` — 2026-12-13 (V20): `stopId` boşsa öğrencinin
  ev durağı kullanılır (yoksa oluşturulur); öğrencinin `addressLine`'ı yoksa `400`. Dolu `stopId` güzergâhtaki
  bir durağı (ör. ortak durak) seçer.
- `PATCH` ek alan `useHomeStop: true` → öğrenci (yeni/aynı) güzergâhta ev durağına alınır. Güzergâh değişip
  `stopId` verilmezse: mevcut durak HOME ise yeni güzergâhtaki ev durağına geçilir, MANUAL ise `400`. Eski HOME
  durak boşaldıysa silinir.
- **Atama panosu** (2026-12-14, ADMIN): sabah ve akşam ayrı yönetilir (bir çocuk iki yönde farklı servislerde olabilir).
  - `GET /api/assignments/board?direction=&date=` (`date` yoksa bugün, Europe/Istanbul) → TÜM aktif öğrenciler, düz
    dizi `[{ studentId, fullName, schoolName, grade, city, district, neighborhood, addressLine, hasAddress,
    assignmentId?, routeId?, routeName?, stopId?, stopName?, validFrom?, validTo? }]` (2026-12-20 V24: + `hasLocation`); atama alanları o yön+tarihte
    aktif atamadan gelir. Sıra: adresi olanlar önce, il › ilçe › mahalle › adres › ad (tr-TR) — aynı mahalledekiler yan yana.
  - `POST /api/assignments/bulk` `{ studentIds[1..500], routeId, validFrom }` → yön güzergâhtan; her öğrenci ev
    durağıyla atanır. O tarihte aynı yönde başka güzergâhta aktif ataması olan öğrenci taşınır (aynı gün başlayan
    atama yerinde değişir, eskisi `validFrom-1`'de biter). Pasif güzergâh `400`. Kısmi başarı: `{ doneStudentIds,
    skipped: [{ studentId, fullName, reason }] }` (adres yok, zaten bu güzergâhta, ileri tarihli çakışma…).
  - `POST /api/assignments/bulk-remove` `{ studentIds, direction, date }` → o tarihte aktif atama `date-1`'de biter;
    `date`'te başlayan atama silinir (durak değişikliği talebine bağlıysa atlanır); boşalan ev durağı silinir. Aynı yanıt biçimi.
- **Otomatik atama önerisi** (2026-12-20, Sprint 7, ADMIN): sistem yalnız öneri üretir; atama yöneticinin
  onayıyla mevcut `POST /api/assignments/bulk` ile yapılır (öneri ucu veri yazmaz).
  - `GET /api/assignments/suggestions?direction=&date=` (`date` yoksa bugün) → o yön+tarihte aktif ataması
    OLMAYAN tüm aktif öğrenciler: `[{ studentId, fullName, schoolId, schoolName, district, neighborhood,
    hasAddress, hasLocation, best: { routeId, routeName, basis, distanceMeters?, sameNeighborhoodCount?,
    nearestStopName?, load, capacity? } | null, alternatives: [aynı şekil, en çok 2], note? }]`.
  - Aday güzergâhlar: o yönde aktif güzergâhlar. Güzergâhın okulu ve öğrencinin okulu doluysa ve farklıysa aday
    değildir. Doluluk: `load` = güzergâhın o tarihte o yöndeki aktif atama sayısı; `capacity` = güzergâhın en son
    seferindeki aracın kapasitesi (sefer yoksa `null`). `load >= capacity` olan güzergâh aday değildir.
  - Puanlama: öğrencinin konumu varsa ve güzergâhta konumlu durak varsa `basis = "DISTANCE"`: en yakın durağa
    kuş uçuşu mesafe (`distanceMeters`, `nearestStopName`); 3 km'den uzak güzergâh aday değildir. Yoksa
    `basis = "NEIGHBORHOOD"`: güzergâhta aynı il/ilçe/mahalleden aktif atanmış öğrenci sayısı
    (`sameNeighborhoodCount` > 0 şart), ikinci ölçüt aynı ilçe. Sıralama: DISTANCE adayları mesafeye göre önce,
    sonra NEIGHBORHOOD adayları sayıya göre; eşitlikte düşük `load`.
  - Aday yoksa `best: null` ve `note`: "Adres yok", "Bu yönde aktif güzergâh yok", "Uygun güzergâh yok
    (okul/kapasite)", "Konum yok ve mahallede atanmış öğrenci yok", "3 km içinde durak yok ve mahallede atanmış
    öğrenci yok". Konumlu öğrencide konumlu durağı olan güzergâh yalnız mesafeyle değerlendirilir (3 km'den
    uzaksa mahalleye düşülmez). "En son sefer" durumu ne olursa olsun en son tarihli seferdir. Okul filtresi
    yalnız `schoolId` ile yapılır (serbest metin okul adı olan öğrenci filtrelenmez).
  - Öneri listesi `best` dolu olanlar önce, sonra il › ilçe › mahalle › ad (tr-TR).
- Aynı öğrenci + aynı yön + çakışan tarih aralığında birden fazla **aktif** atama yasak (overlap kontrolü).
- ADMIN CRUD; PARENT/STUDENT salt-okunur kendi kapsamında.

## 9. Sefer (`/api/trips`)

- `{ routeId, vehicleId, driverId, hostessId?, businessDate, direction, plannedStartTime? }` (`status` her zaman
  sunucuda `PLANNED` başlar). `plannedStartTime` ("HH:mm[:ss]", Europe/Istanbul yerel saat) 2026-11-18'de eklendi.
- 2026-12-16 (V22): aynı araç/şoför/hostes aynı `businessDate`'te **saat aralığı örtüşen** iki (iptal edilmemiş)
  sefere atanamaz (`409`). Aralık = güzergâhın durak saatleri, `targetTime` ve seferin `plannedStartTime`'ının en
  erkeni–en geçi; hiçbiri yoksa eski kural (aynı yön = çakışma). Böylece ikili öğretimde aynı yönde iki sefer olabilir.
  (Eski kural: aynı araç/şoför/hostes aynı `businessDate`+`direction`'da birden fazla sefere atanamaz.) Hostes
  kontrolü 2026-11-18'de eklendi (önceden sadece araç/şoför kontrol ediliyordu).
- 2026-12-21 (Sprint 10): aralık hesabı düzeltildi. `plannedStartTime` varsa aralık
  `[plannedStartTime, plannedStartTime + süre]`; süre = güzergâhın durak saatleri ve `targetTime`'ının en geçi −
  en erkeni (bunlardan en az ikisi yoksa 60 dk; gece yarısını aşarsa 23:59'da kesilir). `plannedStartTime`
  yoksa aralık eskisi gibi güzergâh saatlerinin en erkeni–en geçi; o da yoksa aynı yön = çakışma. Gerekçe: eski
  hesapta planlanan çıkış, durak saatleriyle aynı aralığa katılıyordu; 16:00'ya planlanan bir Toplama seferi
  07:00–16:00'ı kapatıyordu. Hata mesajı biçimi değişmedi.
- `POST /api/trips/{id}/start`, `/complete` — ADMIN + atanmış DRIVER/HOSTESS (değişmedi).
- `POST /api/trips/{id}/cancel` — **2026-11-18'den itibaren SADECE ADMIN** (DRIVER/HOSTESS `403`; bunun yerine
  §23'teki iptal TALEBİNİ açarlar). Body opsiyonel `{ reason }` → `cancellationReason`. Veli/öğrenci ve
  personele bildirim (§21 "Bildirimler").
- `PATCH /api/trips/{id}` (ADMIN, YENİ) — bkz. §21.
- `TripResponse` (2026-11-18): `{ id, routeId, routeName, vehicleId, vehiclePlate, driverId, driverFullName,
  hostessId, hostessFullName, businessDate, direction, status, plannedStartTime, startedAt, completedAt,
  version, cancellationReason, openCancellationRequestId }` — `openCancellationRequestId` sadece
  `GET /api/trips/{id}` yanıtında ADMIN/DRIVER/HOSTESS için dolu olabilir. Plaka alanı, araç uç noktasına
  erişimi olmayan HOSTESS'in sefer kartında plakayı görebilmesi içindir.
- DRIVER/HOSTESS: `GET /api/trips/mine?businessDate=...`
- `GET /api/trips/{id}/roster` (ADMIN tümü; DRIVER/HOSTESS sadece kendi atandığı sefer, aksi halde
  `404`; PARENT/STUDENT erişemez — kendi kapsamları zaten `GET /api/students/{id}/attendance` ile
  karşılanıyor) — seferin güzergâh+yön+`businessDate`'ine göre aktif atanmış TÜM öğrencilerin listesi,
  durak sırasına (`sequenceNo`) göre sıralı, her biri güncel yoklama durumuyla: → `[{ studentId,
  studentFullName, stopId, stopName, sequenceNo, status }]` (`status`: `NONE`/`BOARDED`/
  `DROPPED_OFF`/`ABSENT`). 2026-11-18: her satıra `stopPlannedTime`, `absenceNotice` (aktif veli "servise
  binmeyecek" bildirimi `{ id, note, createdAt, parentFullName }` veya `null` — resmi yoklama DEĞİLDİR) ve
  `pendingCorrectionId` (bekleyen yoklama düzeltme talebi id'si veya `null`) eklendi. 2026-12-16 (V22): `stopNote` (durağın tarif notu) eklendi. DRIVER/HOSTESS'in manuel öğrenci ID girmek zorunda kalmadan gerçek
  yolcu listesini görebilmesi için eklendi (Faz F'den kalma bilinen kapsam boşluğu, Faz I'de kapatıldı).

## 10. Biniş/İniş/Devamsızlık (`/api/trips/{tripId}/attendance-events`)

- `POST .../boardings` `{ studentId }`, `POST .../dropoffs` `{ studentId }`, `POST .../absences` `{ studentId, reason? }`
- Kural: iniş, o öğrenci için o seferde önceden biniş kaydı olmadan kabul edilmez. Aynı sefer+öğrenci+tip
  tekrar edemez (unique). Devamsızlık kaydı varsa aynı öğrenci için aynı sefere biniş eklenemez (ve tersi) —
  çelişki `409`. İşlemi yapan personel o sefere atanmamışsa `404` (kapsam dışı).
- `GET /api/students/{id}/attendance?from=&to=` — nesne bazlı kontrol.

## 11. Sözleşme (`/api/contracts`)

- `GET /api/contracts?studentId=&status=` (ADMIN: tümü; PARENT: sadece bağlı çocukları)
- `GET /api/contracts/{id}` — nesne bazlı kontrol
- `POST /api/contracts` (ADMIN) `{ studentId, monthlyFee, startDate, endDate?, discountAmount? }`
- `PATCH /api/contracts/{id}` (ADMIN)
- `POST /api/contracts/{id}/cancel` (ADMIN) — state machine (bkz. kod), geçmiş silinmez
- Aynı öğrenci için tarih aralığı çakışan iki **ACTIVE** sözleşme yasak.
- `status` değerleri: `ACTIVE`/`CANCELLED`/`EXPIRED`/`PENDING_APPROVAL` (son değer §19'daki veli
  öz-kayıt akışına özel, bkz. aşağıda `POST /api/contracts/{id}/approve`, `/reject`).
- `ContractResponse` artık `studentFullName` alanı da içerir (salt-okunur, görüntüleme amaçlı —
  `studentId` zaten birincil referans). 2026-10-25 eklendi: ADMIN'in §19 onay ekranında hangi
  öğrenciye ait talebi onayladığını görebilmesi için (önceden sadece `studentId` dönüyordu, ekranda
  "Öğrenci #13" gibi anlamsız bir metin gösteriliyordu).

## 12. Aylık ücret / tahakkuk (`/api/billing/charges`, `POST /api/billing/run`)

- `POST /api/billing/run` `{ period: "2026-10" }` (ADMIN, idempotent — aynı dönem+öğrenci için ikinci
  tahakkuk oluşturmaz, var olanı değiştirmeden `skipped` sayar). Ayrıca scheduler ile otomatik (Europe/Istanbul,
  ayın 1'i 03:00) tetiklenir — aynı idempotency kuralına uyar.
- `GET /api/billing/charges?studentId=&period=`

## 13. Ödeme (`/api/payments`)

- `GET /api/payments?studentId=` (ADMIN: tümü; PARENT: sadece kendi çocuğunun ödeme geçmişi)
- `GET /api/payments/{id}` — nesne bazlı kontrol
- `POST /api/payments` `{ studentId, amount, method, note? }` — kalan borçtan fazla ödeme `409`. Aynı
  idempotency key (header: `Idempotency-Key`) ile tekrar istek aynı ödemeyi döner, ikinci kayıt oluşturmaz.
  Aynı anahtar farklı öğrenci/tutar/yöntemle kullanılırsa `409 IDEMPOTENCY_KEY_REUSED` (mevcut ödeme döndürülmez; 2026-12 S-2).
- `POST /api/payments/{id}/cancel` — iptal, geçmiş silinmez, bakiye yeniden hesaplanır.
- `GET /api/students/{id}/statement` — borç/ödeme/bakiye kronolojik ekstre.

## 14. Dashboard / Rapor (`/api/reports/**`) — ADMIN only
- `GET /api/reports/operations/daily-summary?date=` → `{ businessDate, totalTrips, plannedCount,
  inProgressCount, completedCount, cancelledCount, boardingCount, dropoffCount, absenceCount }`
- `GET /api/reports/finance/collections?from=&to=` (tarihler dahil/inclusive, SADECE `status=COMPLETED`
  ödemeler) → `{ from, to, totalCollected, byMethod: [{ method, amount }] }`
- `GET /api/reports/finance/receivables` → `{ totalCharged, totalCollected, totalReceivable }`
  (öğrenci bazında kırılım YOK — kasıtlı, bkz. `GET /api/students/{id}/statement`)

## 15. Bildirim (`/api/notifications`)
- `GET /api/notifications` (kendine gelenler, sayfalı) → liste öğesi `{ id, recipientUserId, channel,
  title, body, read, createdAt }`
- `POST /api/notifications/{id}/read` — idempotent
- ADMIN: `POST /api/notifications/broadcast` (hedef: `targetRole` veya `studentIds`/`parentIds`) — IN_APP +
  e-posta (Mailpit, dev; `@Async` gönderim) → `{ recipientCount }` (benzersiz alıcı sayısı)

## 16. Konum takibi (`/api/tracking`)
- `POST /api/tracking/trips/{tripId}/locations` `{ lat, lng, recordedAt }` — sadece o sefere atanmış DRIVER
  → `{ id, lat, lng, recordedAt }`
- `GET /api/tracking/trips/{tripId}/latest` — rol bazlı kapsam (ADMIN tümü; DRIVER/HOSTESS kendi;
  PARENT/STUDENT ilişkili aktif sefer) → `{ lat, lng, recordedAt, staleSeconds, isOffline }`
  (`isOffline = staleSeconds > 90`)
- **2026-12-18 (Sprint 5, şoför telefonundan sürekli konum):**
  - `POST /api/tracking/trips/{tripId}/locations/batch` `{ points: [{ lat, lng, recordedAt }] }` — sadece o
    sefere atanmış DRIVER, sefer `IN_PROGRESS` (aksi `409`). Telefonun bağlantı koptuğunda biriktirdiği
    noktaları tek seferde gönderir. `points` 1–100 öğe (boş/fazla `400`); her öğe tekil uçla aynı kurallarla
    doğrulanır; hepsi tek işlemde kaydedilir (biri geçersizse hiçbiri yazılmaz). Sıra önemsizdir; `latest`
    zaten `recordedAt`'e göre en yeniyi döner. Aynı `recordedAt` ile tekrar gelen nokta (aynı sefer)
    yinelenmez, sessizce atlanır (istemci yeniden denemesi güvenli). → `{ accepted, skipped }`.
  - Tekil ve toplu uçta `recordedAt` sunucu saatinden **2 dakikadan fazla ileride** olamaz → `400`
    ("recordedAt gelecekte olamaz."). Toplu uçta sefer başlangıcından (`startedAt`) 10 dakikadan
    eski noktalar atlanır (`skipped`'e sayılır); tekil uçta bu kural yoktur.
  - Tekil uç da aynı `recordedAt` tekrarında yeni satır yazmaz, mevcut kaydı döner (idempotent).

## 17. Kurum ayarları (`/api/settings`) — ADMIN only
- `GET/PATCH /api/settings` → `{ id, name, address, phone, reportHeaderNote, defaultMonthlyFee }` (tek
  satır, tenant değil; `PATCH` yarı-kısmi: alan gönderilmezse `null`=değişmez, boş string `""`=temizle).
- `defaultMonthlyFee`: §19'daki veli öz-kayıt akışında yeni sözleşmelerin başlangıç ücreti olarak
  kullanılır. `null` iken self-enrollment `409` döner.

## 18. Kayıt talepleri (`/api/registration-requests`) — sadece ADMIN

Public `POST /api/auth/register-requests`in açtığı talepleri inceleme/onaylama/reddetme — bkz.
docs/SECURITY.md "Kayıt talebi ve ADMIN onayı" (tam davranış kuralları orada).

- `GET /api/registration-requests?status=&page=&size=&sort=` → sayfalı liste. `status` filtresi
  `PENDING_EMAIL_VERIFICATION`/`EMAIL_VERIFIED`/`APPROVED`/`REJECTED`; verilmezse tümü. Liste öğesi:
  `{ id, firstName, lastName, email, status, emailVerifiedAt, approvedAt, rejectedAt, rejectionReason,
  createdAt }` (asla `passwordHash` içermez).
- `GET /api/registration-requests/{id}` → aynı şekil, tekil.
- `POST /api/registration-requests/{id}/approve` `{ role, phone?, licenseNo? }` → SADECE
  `status=EMAIL_VERIFIED` iken izinli (aksi halde `409`). Yeni `app_user` oluşturur (şifre talepten
  kopyalanır), döner: `{ user: { id, fullName, email, phone, role, isActive } }` (mevcut
  `UserResponse` şekli). Role'e özgü domain profili AYRICA oluşturulur (hiçbir satır yazılmadan ÖNCE
  doğrulanır):
  - `role=PARENT` → bağlı bir `parent` satırı (`fullName`=kullanıcı adı, `phone`=bu isteğin `phone`
    alanı, `tcNo=null`) — 2026-10-25'te düzeltildi.
  - `role=HOSTESS` → bağlı bir `hostess` satırı (ek zorunlu alanı yok) — 2026-11-04'te düzeltildi.
  - `role=DRIVER` → `licenseNo` ZORUNLUDUR (`driver.license_no` NOT NULL); boş/eksikse hiçbir satır
    yazılmadan `400` döner. Verilirse bağlı bir `driver` satırı oluşturulur — 2026-11-04'te
    düzeltildi, bkz. değişiklik günlüğü ve docs/KNOWN_LIMITATIONS.md.
  - `role=ADMIN`/`role=STUDENT` → ayrı bir domain profil tablosu yok, sadece `app_user` oluşur.
- `POST /api/registration-requests/{id}/reject` `{ reason? }` → `status` `PENDING_EMAIL_VERIFICATION`
  veya `EMAIL_VERIFIED` iken izinli, `app_user` oluşturmaz.

## 19. Veli öz-kayıt (öğrenci kaydı sihirbazı)

2026-10-25: Yeni onaylanan bir PARENT hesabının, hiç bağlı öğrencisi yoksa, kendi başına İLK
öğrencisini kaydetmesini sağlar (frontend'de zorunlu bir sihirbaz olarak sunulur — bkz.
docs/KNOWN_LIMITATIONS.md). "Kayıt talebi" (§18) akışından farklı olarak ayrı bir "talep" tablosu
YOKTUR: gönderildiğinde gerçek `student`/`contract`/`parent_student_link` kayıtları **anında**
oluşur, ama `contract` `PENDING_APPROVAL` durumuyla başlar ve ADMIN onayına kadar `student`/
`contract` tam olarak "aktif" sayılmaz (frontend bu durumu `GET /api/students` + `GET /api/contracts`
ile kendi türetir, ayrı bir "durum" endpoint'i yoktur).

- `POST /api/parents/me/student-enrollments` (PARENT only) —
  `{ schoolId, relationType, parentPhone, student: { fullName, birthDate, tcNo, grade, gender,
  healthNote? }, address: { city, district, neighborhood, addressLine }, contractAccepted }`.
  `schoolId` zorunlu — §20'deki `school` listesinden seçilir (ADMIN'in tanımladığı bir okul
  DEĞİLSE/aktif değilse `400`); `student.schoolId` + `student.schoolName` (geriye dönük uyum için
  senkron) buradan set edilir.
  `parentId` request body'de YOKTUR — her zaman `@AuthenticationPrincipal`'dan çözülen veliye bağlanır
  (başka bir veliye öğrenci eklenemez). `parentPhone` zorunlu — kayıt talebi formunda (§18) telefon
  toplanmadığı için veli hesabının `phone` alanı genelde boştur; bu akış `parent.phone`'u BU DEĞERLE
  günceller (yan etki, ayrı bir `PATCH /api/parents/me` endpoint'i YOK — zaten doldurulmuşsa üzerine
  yazar). Kurallar:
  - `contractAccepted != true` → `400`.
  - Bu veliye ait zaten `PENDING_APPROVAL` durumda bir başvurusu varsa → `409`. **2026-11-18:** ilk öz-kayıt
    onaylandıktan (`ACTIVE`) sonra veli aynı hesabından ikinci/sonraki çocuğu için başvurabilir (önceden
    `ACTIVE` öğrencisi olan veliye de `409` dönüyordu). Aynı velinin eşzamanlı başvuruları veli satırı
    kilidiyle (`FOR UPDATE`) serileştirilir; onay yine aşağıdaki `approve` ile yapılır ve yeni bir bağ/
    sözleşme ÜRETMEZ (sadece başvuruda oluşan `PENDING_APPROVAL` sözleşme `ACTIVE` olur).
  - `tcNo` başka bir öğrencide kullanılıyorsa → `409` (mevcut `/api/students` ile aynı kural).
  - `institution_settings.defaultMonthlyFee == null` → `409`.
  - Başarılıysa tek transaction'da `Student` (`isActive=true`), `ParentStudentLink` (`isActive=true`,
    `relationType`), `Contract` (`monthlyFee=defaultMonthlyFee`, `startDate=bugün`,
    `status=PENDING_APPROVAL`) oluşturur → `201` `{ student: StudentResponse, contract:
    ContractResponse }`.
- `POST /api/contracts/{id}/approve` (ADMIN) `{ monthlyFee, startDate?, discountAmount? }` — SADECE
  `status=PENDING_APPROVAL` iken izinli (aksi halde `409`). `monthlyFee` zorunlu (ADMIN kurum
  varsayılanını görüp değiştirebilir); `startDate`/`discountAmount` verilmezse mevcut değer korunur.
  §11'deki ACTIVE-overlap kontrolü burada ÇALIŞIR (artık `ACTIVE`'e geçeceği için). Status → `ACTIVE`.
- `POST /api/contracts/{id}/reject` (ADMIN) `{ reason? }` — SADECE `status=PENDING_APPROVAL` iken
  izinli. 2026-11-18: `reason` `contract.rejection_reason`'a yazılır (`ContractResponse.rejectionReason`);
  onay/ret sonucu velilere IN_APP bildirim olarak gönderilir. `contract.status=CANCELLED`, bağlı `student.isActive=false`, bağlı `parent_student_link`
  revoke edilir (`isActive=false`, `revokedAt`) — hiçbir satır silinmez.

## 20. Okul (`/api/schools`)

2026-10-25: Taşıma firmasının servis verdiği okulların ADMIN tarafından yönetilen basit bir referans
listesi — **multi-tenant/firma seçimi DEĞİLDİR** (CLAUDE.md "tek firma" kuralı değişmedi, veri
izolasyonu yok, her ADMIN/personel tüm okullardaki öğrencileri aynı şekilde görür). §19'daki veli
öz-kayıt sihirbazında "okul seç" adımını beslemek için eklendi (Vehicle modülüyle AYNI basit CRUD
deseni).

- `GET /api/schools?q=&isActive=&page=&size=&sort=` (ADMIN: tümü; **PARENT: sadece aktif okullar,
  salt-okunur** — sihirbazdaki seçim listesi için) → sayfalı liste.
- `GET /api/schools/{id}` (ADMIN, PARENT salt-okunur) — detay.
- `POST /api/schools` (ADMIN) `{ name, address?, phone? }` — `name` benzersizdir (büyük/küçük harf
  duyarsız).
- `PATCH /api/schools/{id}` (ADMIN) `{ name?, address?, phone?, isActive? }` — Vehicle modülündeki
  gibi ayrı bir deactivate alt-endpoint'i YOK, `isActive` de bu endpoint üzerinden değiştirilir.
- `SchoolResponse`: `{ id, name, address, phone, isActive, latitude, longitude }`.
- 2026-12-17 (V23) — **okul konumu.** `POST`/`PATCH /api/schools` `latitude`, `longitude` kabul eder (ondalık
  derece, ikisi birlikte; −90..90 / −180..180, aksi `400`); PATCH'te `clearLocation: true` konumu siler
  (koordinatla birlikte `400`). Yanıtta koordinatlar sayı (double) ya da `null`.

## 21. Planlı sefer düzenleme ve operasyon bildirimleri (2026-11-18)

- `PATCH /api/trips/{id}` (ADMIN) `{ plannedStartTime?, vehicleId?, driverId?, hostessId?, removeHostess? }`
  — `null` alan = değişmez; `removeHostess=true` hostesi kaldırır (`hostessId` ile birlikte `400`). Sadece
  `PLANNED` seferde (`409`). Güzergâh/tarih/yön değiştirilemez (yolcu listesini değiştirir — yeni sefer açılır).
  Araç/şoför/hostes aynı iş günü+yönde başka sefere atanmışsa `409`.
- **Kilit sırası ve transaction sınırı:** düzenleme/başlatma/tamamlama/iptal ve §23 iptal talebi onayı önce
  sefer satırını `SELECT ... FOR UPDATE` ile kilitler, durumu kilit altında okunan GÜNCEL değere göre doğrular,
  sonra çakışma sorgularını (SERIALIZABLE) ve yazmaları yapar. Eşzamanlı "başlat" + "düzenle"den ikincisi ya iş
  kuralı `409` ya da serileştirme `409 CONCURRENT_CONFLICT` alır; başlamış seferin ataması sessizce değişmez.
- **Bildirimler** (mevcut `/api/notifications`, kanal `IN_APP`): işlemle AYNI transaction'da yazılır (işlem
  rollback olursa bildirim de oluşmaz). Her olayın deterministik bir anahtarı vardır (`notification.event_key`,
  kısmi benzersiz indeks `(recipient_user_id, channel, event_key)` + `ON CONFLICT DO NOTHING`) — aynı olay
  yeniden işlendiğinde alıcıya ikinci kez gitmez.
  | Olay | Alıcı | Anahtar |
  |---|---|---|
  | Planlanan saat değişti | Yolcu listesindeki öğrenciler + aktif bağlı velileri | `trip:{id}:v{version}:planned-time` |
  | Personel ataması değişti | Çıkarılan ve eklenen şoför/hostes | `trip:{id}:v{version}:assigned:{userId}` / `:unassigned:{userId}` |
  | Araç değişti | Seferin şoför/hostesi | `trip:{id}:v{version}:vehicle` |
  | Sefer iptal edildi (doğrudan veya onaylanan talep) | Öğrenciler + veliler + personel | `trip:{id}:cancelled` |
  | Gecikme kaydı (§23) | Öğrenciler + veliler | `trip-incident:{id}` |
  | Arıza / yol kapanması / iptal talebi (§23) | Aktif ADMIN'ler | `trip-incident:{id}` |
  | Seferi etkileyen durak değişikliği (ADMIN atama güncellemesi `PATCH /api/assignments/{id}` veya onaylanan §25 talebi) | Öğrenci + veliler | `assignment:{id}:stop:{eski}-{yeni}:{validFrom}` / `stop-change-request:{id}:decided` |
  | Talep sonuçları (§23, §24, §25, §19) | Talep sahibi (+ §25'te öğrenci/veliler) | `...:{id}:resolved` / `:decided` / `contract:{id}:approved|rejected` |

## 22. Veli "servise binmeyecek" bildirimi (`/api/trips/{tripId}/absence-notices`)

Resmi yoklama (`attendance_event`) DEĞİLDİR ve onu değiştirmez; görevli öğrenci durağa gelirse binişi mevcut
kurallarla kaydeder.
- `POST` (PARENT) `{ studentId, note? }` → `201` (yeni) / `200` (zaten aktif olan bildirim döner). Kurallar:
  aktif veli–öğrenci bağı (yoksa `404`), öğrenci o seferin yolcu listesinde (`404`), sefer `PLANNED`/
  `IN_PROGRESS` (`409`), öğrenci için o seferde yoklama kaydı yok (`409`). Aynı öğrenci+sefer için tek AKTİF
  bildirim: öğrenci satırı kilidi + kısmi benzersiz indeks `uq_trip_absence_notice_active`.
- `POST /{noticeId}/withdraw` (PARENT, kendi çocuğu) → `200`; yoklama girildiyse veya sefer kapandıysa `409`.
- `GET` (ADMIN; atanmış DRIVER/HOSTESS, aksi `404`) → aktif bildirimler. Ayrıca roster satırında `absenceNotice`.
- `AbsenceNoticeResponse`: `{ id, tripId, studentId, studentFullName, parentFullName, note, status:
  ACTIVE|WITHDRAWN, createdAt, withdrawnAt }`.

## 23. Sefer operasyon kayıtları ve iptal talebi (`/api/trips/{tripId}/incidents`)

- `POST` (ADMIN; atanmış DRIVER/HOSTESS, aksi `404`) `{ type: DELAY|BREAKDOWN|ROAD_CLOSURE|CANCELLATION_REQUEST,
  delayMinutes?, note }` — `note` zorunlu (≤500), `DELAY` için `delayMinutes` 1..600 zorunlu (`400`). Sefer
  `PLANNED`/`IN_PROGRESS` değilse `409`. Bilgi kayıtları `RECORDED`; iptal talebi `OPEN` olarak açılır ve
  **seferin durumunu değiştirmez**. Açık bir iptal talebi varsa yenisi oluşmaz, mevcut talep `200` ile döner
  (`uq_trip_incident_open_cancellation`).
- `GET` (ADMIN; atanmış DRIVER/HOSTESS) → kayıtlar (yeni→eski).
- `POST /{incidentId}/resolve` (ADMIN) `{ approve, note }` — `note` zorunlu; sadece `OPEN` iptal talebi (aksi
  `409`, tekrar sonuçlandırma `409`). `approve=true` → sefer iptal edilir (`cancellationReason=note`, §21
  bildirimleri), `false` → `REJECTED`. Talep sahibine sonuç bildirilir.
- `TripIncidentResponse`: `{ id, tripId, type, status: RECORDED|OPEN|APPROVED|REJECTED, delayMinutes, note,
  reportedByFullName, reportedByRole, createdAt, resolutionNote, resolvedByFullName, resolvedAt }`.

## 24. Yoklama düzeltme / inceleme talepleri (`/api/attendance-corrections`)

- `POST` (DRIVER/HOSTESS kendi atandığı sefer; PARENT aktif bağlı çocuğu ve çocuğun yolcusu olduğu sefer;
  STUDENT/ADMIN `403`) `{ tripId, studentId, requestedStatus?, reason }`. `requestedStatus` ∈
  `NONE|BOARDED|DROPPED_OFF|ABSENT`; DRIVER/HOSTESS (`kind=CORRECTION`) için zorunlu, PARENT (`kind=REVIEW`)
  için opsiyonel. Öğrencinin o seferde mevcut bir kaydı olmalı (`409`); aynı sefer+öğrenci için bekleyen talep
  varsa `409` (`uq_acr_pending`). Talep anındaki durum `sourceStatus` olarak saklanır.
- `GET ?status=&tripId=&page=&size=&sort=` — ADMIN tümü; diğer roller SADECE kendi açtıkları. `GET /{id}` aynı
  kapsam (aksi `404`).
- `POST /{id}/approve` (ADMIN) `{ newStatus?, note? }` — `newStatus` yoksa `requestedStatus` (ikisi de yoksa
  `400`). Talep `PENDING` değilse `409` (talep satırı `FOR UPDATE` — eşzamanlı iki onaydan yalnız biri uygulanır).
  **Eski veri koruması:** güncel durum `sourceStatus`'tan farklıysa `409` — talep verisiyle üzerine yazılmaz
  (yanıtlarda `currentStatus` canlı hesaplanır, `stale=true`). Uygulama: hedef durum geçerli olay kümesine
  çevrilir (`BOARDED`=biniş, `DROPPED_OFF`=biniş+iniş, `ABSENT`=devamsızlık, `NONE`=kayıt yok); fazlalık kayıtlar
  SİLİNMEZ, `voided_at`/`voided_by_correction_id` ile geçersiz işaretlenir (tüm okumalardan düşer), eksikler
  `created_by_correction_id` ile eklenir — biniş/iniş sırası, tekrar kayıt ve devamsızlık çakışması kuralları
  korunur. `audit_log`'a `ATTENDANCE_CORRECTION_APPROVED` (eski/yeni durum, gerekçe, talep eden, karar veren,
  zaman, geçersizlenen/eklenen kayıtlar) yazılır; talep sahibine bildirim.
- `POST /{id}/reject` (ADMIN) `{ reason }` (zorunlu) — `PENDING` değilse `409`; `audit_log`
  `ATTENDANCE_CORRECTION_REJECTED`; talep sahibine bildirim.
- `AttendanceCorrectionResponse`: `{ id, tripId, tripBusinessDate, tripDirection, studentId, studentFullName,
  kind, sourceStatus, requestedStatus, currentStatus, stale, reason, status: PENDING|APPROVED|REJECTED,
  requestedByFullName, requestedByRole, createdAt, decidedByFullName, decidedAt, decisionNote, appliedStatus }`.

## 25. Durak değişikliği talepleri (`/api/stop-change-requests`)

- `GET /options?studentId=&direction=` (ADMIN; PARENT bağlı çocuk, aksi `404`) → o yöndeki AKTİF güzergâhların
  durakları `[{ stopId, stopName, plannedTime, sequenceNo, routeId, routeName }]`. 2026-12-13 (V20): yalnız
  `MANUAL` (ortak) duraklar listelenir — HOME durak başka çocukların adresidir; `POST` HOME durağı `400` ile reddeder.
- `POST` (PARENT) `{ studentId, direction, requestedStopId, effectiveDate, reason? }` — durak aktif güzergâhta ve
  yön uyumlu (`400`), `effectiveDate` ≥ bugün (Europe/Istanbul, `400`), aynı öğrenci+yön için bekleyen talep
  varsa `409` (`uq_scr_pending`). ADMIN'lere bildirim.
- `GET ?status=&page=&size=&sort=` — ADMIN tümü; PARENT kendi açtıkları.
- `POST /{id}/approve` (ADMIN) `{ note? }` — SERIALIZABLE + talep satırı kilidi; tekrar sonuçlandırma `409`.
  Onay anında yeniden doğrulanır: durak aktif/yön uyumlu, yürürlük ≥ bugün, öğrencinin çakışan başka ataması yok
  (aksi `409`). Mevcut atama yürürlük−1 günde kapatılır ve yürürlükten itibaren (eski bitişe kadar) yeni atama
  açılır; mevcut atama aynı gün başlıyorsa sadece güzergâh/durak güncellenir. `audit_log`
  `STOP_CHANGE_APPROVED`. Öğrenci + velilere bildirim.
- `POST /{id}/reject` (ADMIN) `{ reason }` (zorunlu, `400`) — velilere bildirim.
- `StopChangeRequestResponse`: `{ id, studentId, studentFullName, direction, currentStopName, requestedStopId,
  requestedStopName, requestedRouteName, effectiveDate, reason, status, decisionNote, decidedAt, createdAt,
  requestedByFullName, resultingAssignmentId }`.

## 26. Öğrencinin günlük servisi (`GET /api/students/{id}/daily-service?date=`)

ADMIN; PARENT (aktif bağlı çocuk); STUDENT (kendisi); diğerleri `403`, kapsam dışı `404`. `date` yoksa bugün
(Europe/Istanbul). → `[{ tripId, direction, businessDate, status, plannedStartTime, routeName, vehiclePlate,
stopId, stopName, stopPlannedTime, attendanceStatus, absenceNotice, canSubmitAbsenceNotice,
canWithdrawAbsenceNotice, latestIncident: { type, delayMinutes, note, createdAt } | null, cancellationReason,
stopLatitude, stopLongitude, stopNote, schoolName, schoolLatitude, schoolLongitude }]` (stop* üçlüsü V22:
velinin haritasında yalnız kendi çocuğunun durağı; school* üçlüsü V23: güzergâhın okulu, yoksa `null`)
— o gün öğrencinin aktif atamasının güzergâhındaki gidiş/dönüş seferleri (sefer yoksa boş dizi).
`canSubmit…/canWithdraw…` sadece PARENT için `true` olabilir.

## 27. Finans belgeleri (makbuz / ekstre)

- `GET /api/payments/{id}/receipt` ve `GET /api/students/{id}/statement/document` — ADMIN; PARENT sadece aktif
  bağlı çocuğu (aksi `404`); STUDENT/DRIVER/HOSTESS `403`. Yanıt `text/html; charset=UTF-8`,
  `Content-Disposition: attachment; filename="makbuz-{id}.html"` / `"ekstre-{studentId}.html"`. Projede mevcut
  PDF üretimi olmadığı için belge tarayıcıda açılıp yazdırılabilen/PDF'e kaydedilebilen bağımsız bir HTML
  dosyasıdır; veriler mevcut ödeme/ekstre servislerinden gelir. Biçim: `1.250,00 TL` (TRY, tr-TR), tarih
  `dd.MM.yyyy HH:mm` (Europe/Istanbul). BFF passthrough `content-disposition` başlığını iletir.


---

## 28. Sefer ve operasyon bildirimleri (2026-12-20, Sprint 8, V25)

- `NotificationResponse` genişler: `{ id, recipientUserId, channel, title, body, read, createdAt, category,
  link }`. `category` ∈ `TRIP_STATUS`, `APPROACH`, `ATTENDANCE`, `OPERATIONS`, `REQUESTS`, `ANNOUNCEMENT`,
  `REMINDER`, `OTHER` (eski kayıtlar `OTHER`). `link` uygulama içi yol (`/seferler/28`, `/servisim` gibi) veya
  `null`. Mevcut §21 olayları da uygun kategori/link ile yazılır (iptal/saat/araç/personel → `OPERATIONS`,
  talepler → `REQUESTS`, duyuru → `ANNOUNCEMENT`; duyurunun `link`'i `/bildirimler`).
- Yeni `GET /api/notifications/unread-count` → `{ count }` (kendi okunmamış IN_APP) ve yeni
  `POST /api/notifications/read-all` → `{ updated }` (kendi okunmamışları, IN_APP + EMAIL; idempotent). Tüm roller.
- Yeni olaylar (IN_APP; işlemle aynı transaction; §21 `event_key` ile tekrar etmez):

  | Olay | Alıcı | Kategori | Anahtar |
  |---|---|---|---|
  | Sefer başlatıldı | Yolcu listesindeki öğrenciler + aktif velileri | TRIP_STATUS | `trip:{id}:started` |
  | Araç, güzergâh sırasında öğrencinin durağından bir önceki durağa ≤ 100 m geldi VEYA öğrencinin durağına ≤ 400 m (MORNING: öğrencinin alınacağı durak, henüz BOARDING yok; EVENING: bırakılacağı durak, henüz DROPOFF yok; durak konumu yoksa olay yok) | O öğrenci + velileri | APPROACH | `trip:{id}:approach:{studentId}` |
  | Yoklama BOARDING / DROPOFF / ABSENCE kaydı | O öğrenci + velileri | ATTENDANCE | `attendance-event:{id}` |
  | Veli "servise binmeyecek" bildirdi / geri aldı (§22) | Seferin şoför + hostesi | OPERATIONS | `absence-notice:{id}:created` / `:withdrawn` |
  | Sefer oluşturuldu (şoför/hostes atanmış) | Atanan şoför/hostes | OPERATIONS | `trip:{id}:created:{userId}` |
  | Ertesi gün seferleri hatırlatması (her gün 19:00 Europe/Istanbul; ertesi gün PLANNED seferi olan personel; saat sırasıyla özet) | Şoför/hostes | REMINDER | `staff-daily:{userId}:{date}` |
  | Sefer planlanan başlangıçtan 15 dk sonra hâlâ PLANNED (bugün; 5 dk'da bir kontrol) | Aktif ADMIN'ler + seferin personeli | OPERATIONS | `trip:{id}:late-start` |
  | IN_PROGRESS seferde son konum 5 dk'dan eski (veya başlangıçtan 5 dk sonra hiç konum yok; 5 dk'da bir kontrol; sefer başına bir kez) | Aktif ADMIN'ler | OPERATIONS | `trip:{id}:gps-lost` |
  | Yeni hesap kayıt talebi | Aktif ADMIN'ler | REQUESTS | `registration-request:{id}:created` |

- Yaklaşma eşiği 2026-12-20 Chrome denemesinden sonra daraltıldı: 1000 m'de Buca verisinde ilk konumda 15
  ailenin 14'üne birden "yaklaşıyor" gitti. "Önceki durak" ve "durak" konumu yoksa o kural atlanır.
- Yaklaşma kontrolü konum yazımında (§16 tekli ve toplu uç) yapılır; toplu uçta yalnız en yeni nokta ve
  2 dakikadan yeni ise değerlendirilir. Konum yazımı bildirim hatasıyla başarısız olmaz.
- Uygulama kararları: kayıt talebi bildirimi talep e-postası doğrulandığında (`EMAIL_VERIFIED`; sosyal
  girişte hemen) gider, doğrulanmamış talep yöneticiye düşmez. "Ertesi gün" takvim günüdür. 2 dk tazelik
  kuralı yalnız toplu uçta. Yoklama düzeltmesiyle oluşan kayıtlar ATTENDANCE bildirimi üretmez. Zamanlayıcılar
  `app.notifications.scheduler.enabled=false` ile kapatılabilir (testlerde kapalı).
- Metinler Türkçe ve kısa; öğrenci adı ve güzergâh adı içerir, adres içermez.

## 29. Anlık bildirim (Web Push) ve bildirim tercihleri (2026-12-20, Sprint 9, V26)

Tüm roller, yalnız kendi kayıtları. Uygulama içi zil (§15, §28) değişmez; push onun üstüne ek kanaldır.

- `GET /api/push/config` → `{ enabled, publicKey }`. Sunucuda `VAPID_PUBLIC_KEY`/`VAPID_PRIVATE_KEY`/
  `VAPID_SUBJECT` yoksa `{ enabled: false, publicKey: null }` ve push gönderilmez (uygulama normal çalışır).
- `POST /api/push/subscriptions` `{ endpoint, keys: { p256dh, auth }, userAgent? }` → `201` yeni / `200` var olan.
  `endpoint` benzersizdir; başka kullanıcıya kayıtlıysa yalnız aynı `p256dh`/`auth` ile (aynı tarayıcı aboneliği,
  hesap değişimi) mevcut kullanıcıya taşınır, anahtarlar farklıysa `409`. `endpoint` yalnız `https://`; alanlar boş olamaz (`400`). Kullanıcı başına en çok 10 abonelik (en
  eskisi silinir).
  Yanıt `{ id, endpoint, userAgent, createdAt }` (anahtarlar dönmez). Doğrulama: `endpoint` ≤ 2048 karakter,
  https, port yok ya da 443, IP/`localhost` değil ve izinli push servislerinden biri (varsayılan tam host:
  `fcm.googleapis.com`, `updates.push.services.mozilla.com`, `web.push.apple.com`; alt alan son eki:
  `notify.windows.com`, `push.apple.com`; `PUSH_ALLOWED_ENDPOINT_HOSTS` / `PUSH_ALLOWED_ENDPOINT_HOST_SUFFIXES`
  ile değişir; liste boşsa her şey reddedilir). `p256dh` 65 baytlık sıkıştırılmamış P-256 noktası, `auth` 16 bayt
  (base64url); aksi `400`. Gönderimde host yeniden denetlenir, yönlendirme izlenmez (SSRF koruması).
- `DELETE /api/push/subscriptions?endpoint=...` → `204` (yalnız kendi aboneliği; yoksa da `204`).
- `GET /api/notification-preferences` → `[{ category, pushEnabled, locked }]` (§28 kategorilerinin hepsi, `OTHER`
  hariç; kayıt yoksa `pushEnabled: true`). `locked: true` olan kategori `OPERATIONS`'tır (iptal, saat değişikliği,
  "binmeyecek", operasyon uyarıları): her zaman açıktır.
- `PUT /api/notification-preferences` `{ items: [{ category, pushEnabled }] }` → güncel liste. `OPERATIONS` için
  `pushEnabled: false` → `400`; bilinmeyen kategori → `400`.
- Gönderim: IN_APP bildirimi gerçekten YENİ yazıldığında (tekrar engellenen kayıtlar hariç) işlem commit
  olduktan sonra, işlemden bağımsız ve asenkron; alıcının o kategori için `pushEnabled` olması ve aboneliği
  olması gerekir. Yük `{ id, title, body, category, link }` (adres içermez). TTL: `APPROACH`/`TRIP_STATUS`
  15 dk, diğerleri 24 saat; `APPROACH`/`TRIP_STATUS`/`ATTENDANCE` yüksek öncelik. Push servisi `404`/`410`
  dönerse abonelik silinir; diğer hatalar loglanır (`failure_count`), ana işlemi etkilemez. `OTHER` kategorisi
  ayarlanamaz (PUT'ta `400`) ve her zaman gönderilir.
- Tarayıcı tarafı: `/sw.js` service worker bildirimi gösterir; tıklanınca `link` (yalnız `/` ile başlayan
  uygulama içi yol) açılır. iPhone'da push yalnız site ana ekrana eklendiğinde (iOS 16.4+) çalışır; bunun için
  `manifest.webmanifest` (standalone) sunulur.

## 30. Bağlantısız yoklama (2026-12-21, Sprint 10, V27)

§10'daki `POST .../boardings`, `.../dropoffs`, `.../absences` gövdelerine iki OPSİYONEL alan eklenir (yoksa
davranış birebir eskisi gibidir):

- `clientEventId` (UUID string): istemcinin kayda verdiği kimlik. Aynı `clientEventId` ile kayıt zaten varsa
  ve sefer + öğrenci + tür aynıysa yeni satır yazılmaz, mevcut kayıt `200` ile döner (ilk yazımda `201`;
  `clientEventId` olmayan istekler eskisi gibi `200`).
  Aynı `clientEventId` başka sefer/öğrenci/tür için kullanılmışsa `409`. Biçim bozuksa `400`.
- `recordedAt` (ISO-8601 an): kaydın telefonda alındığı gerçek zaman. Yalnız `clientEventId` ile birlikte
  dikkate alınır; tek başına gelirse yok sayılır ve sunucu saati yazılır. Sunucuya ulaşma anı ayrıca `received_at`
  sütununda (her zaman sunucu saati) tutulur. Sunucu saatinden
  2 dk'dan fazla ileride ise `400`; seferin `startedAt`'ından 5 dk'dan fazla önce ise `400`.
  Sefer `COMPLETED` ise `completedAt`'tan sonra olamaz (`400`).

Durum kuralı genişler: canlı yoklama yine yalnız `IN_PROGRESS` seferde girilir; ANCAK `clientEventId` VE
`recordedAt` birlikte verilmişse sefer `COMPLETED` olsa da, sefer bitişinden itibaren 12 saat içinde ve
`recordedAt ≤ completedAt` olmak şartıyla kabul edilir (telefonda bekleyen kayıt geç gönderildi). Diğer
durumlarda (`PLANNED`, `CANCELLED`, 12 saat geçmiş) mevcut `409` mesajı. Diğer §10 kuralları (inişten önce
biniş, devamsızlık ↔ biniş çelişkisi, unique) aynen geçerlidir; idempotent tekrar bu kontrollere takılmaz.
Sefer kapandıktan sonraki geç kayıt, o sefer + öğrenci için yönetici düzeltmesi (düzeltme kaydı ya da geçersiz
sayılmış kayıt) varsa `409` alır; geç kayıtlar sunucu günlüğüne yazılır.

- Yanıt gövdesi değişmez; `AttendanceEventResponse`'a `clientEventId` (veya `null`) eklenir.
- Bildirim: geç gönderilen kayıt da §28 ATTENDANCE bildirimini üretir (olay anahtarı aynı, tekrar etmez);
  idempotent tekrar bildirim üretmez.
- Frontend (DRIVER/HOSTESS yoklama ekranı): her işlem önce cihazdaki kuyruğa yazılır (tarayıcı deposu,
  sefer bazında, en çok 200 kayıt), ekranda hemen "telefonda bekliyor" işaretiyle görünür, sırayla gönderilir
  (çevrim içi olunca, sayfa görünür olunca ve 15 sn'de bir). Ağ hatası/5xx/408/429 → sırada kalır ve tekrar
  denenir; diğer 4xx → kayıt "gönderilemedi" olarak gerekçesiyle listelenir ve kullanıcı kaldırabilir. Bekleyen
  kayıt varken "Seferi bitir" önce kuyruğu göndermeyi dener; gönderilemeyen varsa uyarır. Konum kuyruğu
  (Sprint 5) ile birlikte tek şeritte "N kayıt telefonda bekliyor" gösterilir. Çıkışta kuyruk silinmez
  (kayıt kaybolmasın); başka kullanıcı girişinde o kullanıcıya ait olmayan kuyruk gönderilmez.

## 31. Yönetici raporları (2026-12-22, Sprint 11; migration yok)

Hepsi `/api/reports/**` altında, SADECE ADMIN (RBAC satırı mevcut). Ortak kurallar:
- Tarihler `YYYY-MM-DD`, dahil (inclusive), Europe/Istanbul iş günü (`trip.business_date`). `from > to` veya aralık
  366 günden uzun → `400`. Eksik zorunlu parametre → `400`. Bilinmeyen `schoolId`/`routeId`/`driverId` → boş sonuç
  (404 değil).
- Saatler yerel `HH:mm`. Gecikme dakikası = `startedAt` (yerel) − `plannedStartTime`, tam sayıya yuvarlanır; negatif
  olabilir (erken çıkış). **Zamanında** = gecikme ≤ 5 dk; **geç** = > 5 dk. `plannedStartTime` yoksa gecikme `null` ve
  zamanında/geç sayımlarına girmez.
- "Gerçekleşen sefer" = `startedAt` dolu ve `status` ∈ {`IN_PROGRESS`, `COMPLETED`}. İptal edilenler ayrıca sayılır.
- Yoklama hesabında geçersiz sayılmış (voided) kayıtlar yok sayılır; düzeltme kayıtları dahildir (güncel durum).
- `format=csv` verilirse aynı veri CSV dosyası olarak döner (`text/csv; charset=UTF-8`, başta UTF-8 BOM, ayraç `;`,
  ondalık ayırıcı `,`, satır sonu CRLF, başlık satırı Türkçe). `Content-Disposition: attachment` ve dosya adı
  `rapor-<tür>-<from>_<to>.csv` (aylıkta `rapor-aylik-<YYYY-MM>.csv`). Excel'de doğrudan açılır. Hücre (baştaki boşluklar atlanınca) `=`, `+`, `-`,
  `@` (tam genişlikli biçimleri dahil) ya da tab/CR/LF ile başlıyorsa başına `'` eklenir (CSV formül enjeksiyonu);
  `;`, `,`, `"` veya satır sonu içeren hücreler tırnaklanır. Bilinmeyen `format` → `400`.

### `GET /api/reports/attendance?from=&to=&schoolId?&routeId?`
Öğrenci bazında devam. Her gerçekleşen seferde, o seferin yolcu listesindeki (roster kuralı, §9) her öğrenci için
sonuç: BOARDING (biniş var) → `boarded`, ABSENCE → `absent`, hiçbiri → `noRecord`.
→ `{ from, to, totals: { students, trips, boarded, absent, noRecord, attendanceRate }, rows: [{ studentId, fullName,
schoolName, routeNames: [..], trips, boarded, absent, noRecord, absenceRate }] }`
- `absenceRate` = `absent / trips` (0–1, 4 basamak; `trips = 0` ise 0). `attendanceRate` = `boarded / trips` toplamı.
- Sıra: `absenceRate` azalan, sonra `absent` azalan, sonra ad. Hiç sefere girmemiş öğrenci listelenmez.
- `routeId` filtresi o güzergâhın seferleriyle sınırlar; `schoolId` öğrencinin okuluna göre süzer.

### `GET /api/reports/punctuality?from=&to=&routeId?&driverId?`
→ `{ from, to, summary: { totalTrips, startedCount, cancelledCount, notStartedCount, onTimeCount, lateCount,
avgDelayMinutes }, byRoute: [{ routeId, routeName, trips, started, cancelled, onTime, late, avgDelayMinutes }],
byDriver: [{ driverId, driverName, trips, started, cancelled, onTime, late, avgDelayMinutes }], trips: [{ tripId,
businessDate, routeName, direction, driverName, plannedStartTime, startedTime, delayMinutes, status }] }`
- `totalTrips` tüm seferler (iptal dahil); `notStartedCount` = `totalTrips − startedCount − cancelledCount` (PLANNED kalanlar; ayrıca başlama zamanı kaydı eksik tutarsız seferler — Sprint 13: özet, tablo satırlarının toplamıdır). `avgDelayMinutes` yalnız gecikmesi
  hesaplanabilen gerçekleşen seferler üzerinden (1 ondalık; yoksa `null`).
- `trips` tarih + planlanan saate göre sıralı, en çok 2000 satır (fazlası kesilir, `truncated: true` eklenir).
- CSV: `trips` satırları.

### `GET /api/reports/occupancy?from=&to=&routeId?`
→ `{ from, to, routes: [{ routeId, routeName, direction, assigned, capacity, loadPercent, trips, avgBoarded,
maxBoarded }] }`
- `assigned` = `to` tarihinde güzergâhın aktif atama sayısı (o yön). `capacity` = aralıktaki en son seferin aracının
  kapasitesi; aralıkta sefer yoksa güzergâhın en son seferinin aracı; hiç yoksa `null`. `loadPercent` = `assigned /
  capacity × 100` (tam sayı; kapasite yoksa `null`). `avgBoarded` (1 ondalık) / `maxBoarded`: gerçekleşen seferlerde
  biniş sayısı. Yalnız aktif güzergâhlar; `loadPercent` azalan sıralı (null en sonda).
- CSV: `routes` satırları.

### `GET /api/reports/monthly-summary?month=YYYY-MM`
→ `{ month, operations: { totalTrips, completed, cancelled, onTime, late, avgDelayMinutes, boarded, absent,
attendanceRate }, finance: { charged, collected, byMethod: [{ method, amount }], receivableTotal },
topAbsentees: [attendance satırı, en çok 5, `absent > 0` olanlar] }`
- `charged` = o ayın (`monthly_charge.period`) tahakkuk toplamı; `collected` = ay içindeki `COMPLETED` ödemeler;
  `receivableTotal` = rapor anındaki toplam alacak (§14 receivables ile aynı). Tutarlar 2 ondalık.
- Geçersiz `month` → `400`. CSV: "Bölüm;Kalem;Değer" biçiminde anahtar-değer satırları.

Uygulama notları (2026-12-22, backend teslimi):
- Tutarlar (`charged`, `collected`, `byMethod[].amount`, `receivableTotal`) diğer finans uçları gibi 2 ondalıklı
  metin (`"2500.50"`); oranlar ve ortalamalar (`attendanceRate`, `absenceRate`, `avgDelayMinutes`, `avgBoarded`) JSON
  sayı. `format` boş veya `json` → JSON.
- Devam `totals.trips` = öğrenci-sefer sayısı (satırların `trips` toplamı), farklı sefer sayısı değil; böylece
  `boarded + absent + noRecord = trips`. Bir öğrencinin durumu öncelikle: iniş veya biniş → `boarded`, devamsızlık →
  `absent`.
- Dakiklikte `truncated` her zaman vardır (`false`/`true`). `byRoute` ve `byDriver` ada göre sıralı.
- Dolulukta `avgBoarded`/`maxBoarded` gerçek binen sayısıdır (yolcu listesiyle sınırlı değil); gerçekleşen sefer
  yoksa `null`. `loadPercent` 100'ü aşabilir.
- CSV'de yön/durum/ödeme yöntemi arayüz etiketleriyle (Toplama, Tamamlandı, Nakit…) yazılır; `'` öneki yalnız metin
  hücrelerine eklenir (sayılar sayı kalır).

Frontend (`/raporlar`, ADMIN): mevcut günlük özet + tahsilat sekmelerine "Devam", "Dakiklik", "Doluluk", "Aylık özet"
sekmeleri; tarih aralığı (varsayılan bu ay) ve filtreler, sıralanabilir tablolar, ek bağımlılık olmadan CSS ile basit
çubuk göstergeler (doluluk yüzdesi, devamsızlık oranı, gecikme), her sekmede "Excel'e aktar" (CSV indirir).

## 32. Ödeme hatırlatmaları ve borçlu listesi (2026-12-23, Sprint 12, V28)

### Ayarlar (§17'ye ek)
`GET/PATCH /api/settings` iki alan daha taşır:
- `paymentDueDay` (1–28 veya `null`): her dönemin (ayın) son ödeme günü. `null` → otomatik hatırlatmalar kapalı,
  borçlu listesinde gecikme hesaplanmaz (`dueDate`/`daysOverdue` `null`).
- `reminderDaysBefore` (0–10, varsayılan 3): son ödeme gününden kaç gün önce "yaklaşan" hatırlatma gider.
- Aralık dışı değer → `400`. PATCH kuralı §17 ile aynı (gönderilmeyen alan değişmez); `paymentDueDay`'i
  kapatmak için `"paymentDueDay": 0` gönderilir (0 → `null` saklanır).

### Borç hesabı (tek kural, her yerde aynı)
- Öğrenci bakiyesi = tahakkuklar − `COMPLETED` ödemeler (§13 ile aynı).
- Ödemeler tahakkuklara **en eski dönemden başlayarak** dağıtılır (FIFO). Tamamen karşılanmamış dönemler
  "ödenmemiş"tir; her birinin kalan tutarı ayrı hesaplanır.
- Bir dönemin son ödeme tarihi = o dönemin `paymentDueDay`'i (`YYYY-MM-<gün>`). Bugün (Europe/Istanbul) bu
  tarihten **sonra** ise dönem gecikmiştir. Son gün içinde gecikme yoktur.
- `overdueAmount` = gecikmiş dönemlerin kalan toplamı; `daysOverdue` = bugün − en eski gecikmiş dönemin son ödeme
  tarihi (gün); gecikme yoksa 0.

### Otomatik hatırlatmalar (zamanlayıcı)
Her gün 10:00 (Europe/Istanbul) çalışır; `paymentDueDay` `null` ise hiçbir şey yapmaz. Alıcılar: öğrencinin aktif
veli bağı olan ve hesabı aktif velileri. Kategori `REMINDER`, link `/odemeler`. Uygulama içi + telefon bildirimi
(§28/§29 kuralları ve tercihleri geçerli). Tutar ve adres bildirim metnine **yazılmaz** (telefon kilit ekranında
görünür); metin öğrencinin adını ve dönemi içerir.
- **Yaklaşan:** bugün, son ödeme tarihinden `reminderDaysBefore` gün önce ile son gün arasındaysa ve dönemin kalanı
  > 0 ise → "Servis ücreti hatırlatması": "<Ad> için <Ay Yıl> servis ücretinin son ödeme günü <gün Ay>." Olay
  anahtarı `pay-due:<studentId>:<period>` (her öğrenci-dönem-veli için bir kez; sunucu birkaç gün kapalı kalsa da
  pencere içinde yetişir).
- **Gecikti:** dönem gecikmişse ve kalan > 0 ise → "Ödeme gecikti": "<Ad> için <Ay Yıl> servis ücretinin son ödeme
  günü geçti. Ödeme yaptıysanız bu mesajı dikkate almayın." Anahtar `pay-late:<studentId>:<period>` (bir kez).
  Yalnız son ödeme tarihi son 45 gün içinde olan dönemler için gönderilir (ayar ilk açıldığında eski borçlar için
  toplu bildirim yağmaz).
- Sözleşmesi bitmiş/pasif öğrencinin borcu varsa da gönderilir (borç sürer). Velisi olmayan öğrenci atlanır.

### `GET /api/billing/debtors?minDaysOverdue?&schoolId?&q?&format?` — ADMIN
Bakiyesi > 0 olan öğrenciler → `{ asOf, dueDay, totals: { students, balance, overdueAmount }, rows: [{ studentId,
fullName, schoolName, parents: [{ parentId, fullName, phone }], balance, overdueAmount, unpaidPeriods: ["2026-11",
..], oldestUnpaidPeriod, dueDate, daysOverdue, lastReminderAt }] }`
- Tutarlar 2 ondalıklı metin (§13 gibi). `lastReminderAt`: o öğrenci için velilere gönderilmiş son ödeme
  hatırlatmasının (otomatik veya elle) zamanı, yoksa `null`.
- Sıra: `daysOverdue` azalan, `overdueAmount` azalan, ad. `minDaysOverdue` (≥0) süzer; `q` öğrenci/veli adında
  arar (büyük/küçük harf duyarsız, Türkçe); `schoolId` okul.
- `format=csv` → §31 CSV kuralları, dosya `borclu-veliler-<YYYY-MM-DD>.csv`, başlık
  `Öğrenci ID;Öğrenci;Okul;Veliler;Telefon;Bakiye;Geciken tutar;Ödenmemiş dönemler;En eski dönem;Gecikme (gün);Son hatırlatma`.

### `POST /api/billing/debtors/reminders` `{ studentIds: [..] }` — ADMIN, "tek tıkla hatırlat"
1–200 öğrenci (boş/fazla `400`). Her öğrenci için bakiyesi > 0 ise velilerine elle hatırlatma gider:
"Ödeme hatırlatması": "<Ad> için ödenmemiş servis ücretiniz bulunuyor. Ayrıntılar Ödemeler sayfasında."
(Başlık, otomatik "yaklaşan" hatırlatmanın "Servis ücreti hatırlatması" başlığından ayrıdır — Sprint 13.)
Anahtar `pay-manual:<studentId>:<YYYY-MM-DD>` → aynı öğrenciye günde bir kez.
→ `200 { sent: [studentId..], skipped: [{ studentId, reason }], recipientCount }`; `reason` ∈ `NO_DEBT`,
`NO_PARENT`, `ALREADY_SENT_TODAY`, `NOT_FOUND`. Hepsi atlansa da `200`.

Uygulama notları (2026-12-23, backend teslimi):
- Yaklaşan penceresi `dueDate − reminderDaysBefore ≤ bugün ≤ dueDate`; gecikti `dueDate < bugün` ve `dueDate ≥ bugün − 45`.
  Metinlerde öğrencinin ad soyadı kullanılır. Zamanlayıcı `app.notifications.scheduler.enabled=false` ile kapanır.
- Borçlu listesinde `dueDate` en eski ödenmemiş dönemin son ödeme tarihidir (henüz gecikmemiş olabilir). Son ödeme
  günü yokken listede `daysOverdue`/`dueDate` `null`, ekstrede `daysOverdue` 0 ve `overdueAmount` "0.00".
  `minDaysOverdue` `null` gecikmeyi 0 sayar. `totals` süzülmüş satırlar üzerinden. Sıra eşitliğinde Türkçe ad sırası.
- `parents` aktif bağı olan tüm velileri gösterir (hesabı pasif olsa da, telefonla arama için); hatırlatma yalnız hesabı
  aktif velilere gider, hiçbiri yoksa `NO_PARENT`. Elle hatırlatmada kontrol sırası NOT_FOUND → NO_DEBT → NO_PARENT →
  ALREADY_SENT_TODAY; yinelenen id bir kez işlenir; `recipientCount` farklı veli hesabı sayısı.
- `minDaysOverdue`/`schoolId` sayı değilse veya `minDaysOverdue` negatifse `400`; bilinmeyen `schoolId` boş liste.
- CSV'de telefon `0532 123 45 67` biçiminde yazılır (Excel baştaki 0'ı silmesin).

Frontend:
- `/ayarlar`: "Ödeme" bölümü — son ödeme günü (boş = kapalı) ve kaç gün önce hatırlatılacağı.
- `/odemeler` (ADMIN) içinde ya da yeni "Borçlu veliler" sekmesi/sayfası: liste, filtreler, satır başına "Hatırlat",
  seçilenlere toplu "Hatırlat", "Excel'e aktar"; son hatırlatma zamanı görünür.
- Veli `/odemeler`: gecikmiş dönem varsa üstte uyarı (mevcut ekstre verisinden; ek uç yok) — son ödeme günü
  ayarlıysa "Son ödeme günü: ayın X'i" bilgisi. Bunun için `GET /api/students/{id}/statement` yanıtına
  `paymentDueDay` (null olabilir) ve `overdueAmount`, `daysOverdue` alanları eklenir (yalnız ek alan).

## 33. Servis planı, tatil takvimi ve günlük değişiklikler (2026-12-23, Sprint 14, V29)

Amaç: yönetici seferleri her gün tek tek açmaz. Güzergâh başına kalıcı bir **servis planı** girer; sistem seferleri
plandan üretir. Günlük değişiklik (ör. şoför izinli) yalnız o günün seferinde yapılır ve etkilenen herkese bildirilir.
Öğrenci atamaları (§8) zaten tarih aralıklıdır, değişmez. Tüm uçlar yalnız ADMIN.

### Plan
- `GET /api/service-plans?routeId=&activeOn=` (`activeOn` tarih; verilirse o gün geçerli planlar) → `[ServicePlanResponse]`
  sıra: güzergâh adı (tr-TR), `validFrom`.
- `GET /api/service-plans/{id}`, `POST /api/service-plans`, `PATCH /api/service-plans/{id}`, `DELETE /api/service-plans/{id}`.
- İstek `{ routeId, vehicleId, driverId, hostessId?, plannedStartTime?, weekdays, validFrom, validTo? }`.
  `weekdays`: `["MONDAY",…,"SUNDAY"]` en az bir gün (varsayılan istemcide Pzt–Cum). `plannedStartTime` "HH:mm".
  PATCH: `null` alan = değişmez; `removeHostess: true`, `clearValidTo: true`. `routeId` değiştirilemez (`400`).
- `ServicePlanResponse` `{ id, routeId, routeName, direction, targetTime, vehicleId, vehiclePlate, driverId,
  driverFullName, hostessId, hostessFullName, plannedStartTime, weekdays, validFrom, validTo, version }`.
- Kurallar: güzergâh, araç, şoför, hostes aktif olmalı (`400`). `validTo < validFrom` `400`. `validFrom` geçmiş
  olabilir ama üretim yalnız bugünden ileriye yapılır. Aynı güzergâhta tarih aralığı VE hafta günleri kesişen iki
  plan olamaz (`409`). Aynı araç/şoför/hostes, kesişen tarih + gün + saat aralığında (§9 Sprint 10 aralık kuralı)
  iki plana konamaz (`409`, mesajda çakışan güzergâh adı).
- `DELETE`: plan bitirilir. `validFrom > bugün` ise plan silinir; değilse `validTo = dün` olur. Her iki durumda
  bugünden itibaren plandan üretilmiş, `manuallyModified=false`, `PLANNED` seferler kaldırılır (bkz. "Sefer kaldırma").

### Üretim
- Ufuk: bugün (Europe/Istanbul) + 13 gün (`app.service-plan.horizon-days=14`). Her gün 01:00'de zamanlayıcı ufku
  doldurur; plan oluşturma/güncelleme ve tatil silme sonrası da aynı işlemde hemen çalışır.
- Bir tarih için sefer üretilir ⇔ plan o tarihte geçerli, gün `weekdays`'te, tarih tatil değil, güzergâh aktif ve
  o güzergâh+tarih+yönde bu plana bağlı bir sefer (iptal edilmiş dahil) henüz yok. Üretilen sefer `PLANNED`,
  `servicePlanId` dolu, `manuallyModified=false`, alanlar plandan.
- Personel çakışması (§9) varsa o gün atlanır; sonuç listesinde `reason` ile döner ve bir kez (anahtar
  `service-plan:{planId}:skip:{date}`) aktif ADMIN'lere OPERATIONS bildirimi gider.
- Üretilen seferler için §28 "Sefer oluşturuldu" bildirimi GÖNDERİLMEZ (14 günlük spam); personel planı
  "Plan oluşturuldu/değişti" bildirimiyle ve 19:00 hatırlatmasıyla öğrenir.
- `POST /api/service-plans/generate` → `{ created, skipped: [{ planId, routeName, date, reason }] }` ("Şimdi oluştur").
- `POST /api/service-plans/{id}/trips` `{ date }` → ufuk dışındaki (veya kaldırılmış) bir gün için seferi plandan
  hemen oluşturur (`201 TripResponse`); kural ihlali `409`/`400`. Takvimde ufuk dışı güne tıklanınca kullanılır.

### Plan güncelleme etkisi
- Araç/şoför/hostes/saat değişirse: bugünden itibaren bu plana bağlı, `PLANNED`, `manuallyModified=false` seferler
  aynı işlemde güncellenir (çakışan gün atlanır, sonuçta döner). Elle değiştirilmiş günler korunur.
- Gün/tarih aralığı değişirse: artık plana uymayan (aynı koşullu) seferler kaldırılır, yeni günler üretilir.
- PATCH yanıtı `{ plan: ServicePlanResponse, updatedTrips, removedTrips, createdTrips, skipped: [...] }`.

### Sefer kaldırma (plan/tatil kaynaklı)
- Bağlı kaydı olmayan (`trip_absence_notice`, `trip_incident`, yoklama, konum yok) `PLANNED` sefer silinir; bağlı
  kaydı olan sefer silinmez, iptal edilir (`cancellationReason`: "Servis planı değişti" / "Tatil: {ad}").
  §21'in sefer başına iptal bildirimi bu yolla GÖNDERİLMEZ; yerine aşağıdaki özet bildirim gider.

### Tatil takvimi
- `GET /api/service-holidays?year=` → `[{ id, date, name }]` tarih sırasıyla.
- `POST /api/service-holidays` `{ from, to?, name }` (aralıktaki her gün için bir kayıt; var olan gün atlanır; en çok
  60 gün; `name` 1–100) → `{ created: [...], skippedDates: [...] }`.
- `DELETE /api/service-holidays/{id}` → `204`; o gün ufuk içindeyse plan üretimi hemen çalışır.
- Tatil eklenince o günlerin plandan üretilmiş `PLANNED` seferleri (elle değiştirilmiş olanlar dahil) kaldırılır.

### Günlük değişiklik
- Tek gün: mevcut `PATCH /api/trips/{id}` (§21). Plana bağlı seferde başarılı PATCH `manuallyModified=true` yapar.
- Toplu: `POST /api/trips/bulk-update` `{ tripIds[1..200], vehicleId?, driverId?, hostessId?, removeHostess?,
  plannedStartTime? }` (en az bir alan) — her sefere §21 PATCH kuralları ayrı ayrı uygulanır, kısmi başarı:
  `{ doneTripIds, skipped: [{ tripId, reason }] }`.
- Toplu iptal: `POST /api/trips/bulk-cancel` `{ tripIds[1..200], reason? }` — her sefere §9 iptal kuralı; aynı yanıt biçimi.
- `TripResponse` + `servicePlanId`, `manuallyModified`.

### Aylık takvim
- `GET /api/service-plans/calendar?month=YYYY-MM` →
  `{ month, days: [{ date, weekday, holiday: { id, name } | null }], routes: [{ routeId, routeName, direction,
  targetTime, cells: [{ date, kind, tripId, status, plannedStartTime, vehiclePlate, driverFullName,
  hostessFullName, servicePlanId, manuallyModified }] }] }`.
- `kind`: `TRIP` (gerçek sefer; plana bağlı olsun olmasın), `PROJECTED` (ufuk dışı ama plan o gün sefer
  öngörüyor; `tripId` null, alanlar plandan), `NONE` (boş gün). Bir güne birden çok sefer düşerse (ikili öğretim)
  hücre dizisinde aynı `date` birden fazla kez yer alabilir. Satırlar: aktif güzergâhlar + o ay seferi olan
  pasif güzergâhlar; sıra yön, `targetTime`, ad.

### Bildirimler (IN_APP + push, kategori OPERATIONS, adres ve tutar YOK; işlemle aynı transaction)
| Olay | Alıcı | Anahtar |
|---|---|---|
| Plan oluşturuldu | Planın şoför/hostesi | `service-plan:{id}:v{version}:staff:{userId}` |
| Plan değişti (araç/şoför/hostes/saat/günler) | Çıkarılan + eklenen + kalan personel; güzergâhın o günkü yolcuları (öğrenci + aktif veliler) yalnız saat/araç/şoför/hostes değiştiyse | `service-plan:{id}:v{version}:{userId}` |
| Tatil eklendi (sefer kaldırıldıysa) | Kaldırılan seferlerin yolcuları + velileri + personeli; kişi başı tek özet | `service-holiday:{id}:{userId}` |
| Tek gün değişikliği (§21 PATCH) | §21'deki alıcılar + **ek olarak** araç/şoför/hostes değişikliğinde yolcular ve velileri | mevcut anahtarlar + `trip:{id}:v{version}:passengers` |
| Toplu değişiklik / toplu iptal | Etkilenen yolcu + veli + personel; istek başı, kişi başı TEK özet (tarih listesiyle) | `trip-bulk:{requestId}:{userId}` |

- Yolcular: güzergâh + yön + o tarihte aktif atamalı öğrenciler (§9 roster ile aynı). Plan bildirimi için
  "o gün" = değişikliğin ilk etkilediği gün.
- Örnek metinler: "Buca 30 Ağustos Toplama: 6 Ocak'tan itibaren şoför Emre Çelik.", "Buca 30 Ağustos Toplama:
  7, 8, 9 Ocak günleri araç 35 ABC 123.", "1 Ocak (Yılbaşı) servis yok.". `link`: personel için `/seferler`,
  veli/öğrenci için `/servisim`, ADMIN için `/servis-plani`.

### Uygulama notları (2026-12-23, backend/frontend teslimi)
- `POST /api/service-plans` → `201 ServicePlanResponse` (üretim aynı işlemde yapılır, sayılar dönmez);
  `DELETE` → `204`; `POST /api/service-holidays` → `201 { created, skippedDates }`; `POST /{id}/trips` → `201`.
- Plan silme: `validFrom >= bugün` ise plan silinir (bugün başlayan planda `validTo = dün` CHECK'i bozardı).
  Silinen/bitirilen planın personeline "Servis planı sona erdi" bildirimi gider (yolculara gitmez).
- Üretici, aynı güzergâh+gün+yönde iptal edilmemiş elle açılmış (plansız) sefer varsa yeni sefer açmaz ve atlandı
  saymaz (çift sefer önlenir). Planın aracı/şoförü/hostesi sonradan pasifse o gün atlanır ve ADMIN'e bildirilir.
- `POST /{id}/trips`: geçmiş gün, planın öngörmediği gün, pasif güzergâh `400`; tatil veya bu plana bağlı iptal
  edilmemiş sefer `409`. Tek ve açık istek olduğundan §28 "Sefer oluşturuldu" bildirimi gider.
- Plan bildirim anahtarı değişiklik ÖNCESİ sürümü kullanır (`service-plan:{id}:v{öncekiVersion}:{userId}`);
  çıkarılan personel ayrı metin alır. Tatil özetinde anahtar istekte oluşan ilk tatil kaydının id'sidir.
- Toplu işlemler: her sefer kendi transaction'ında; özet bildirim en sonda ayrı transaction'da (o düşerse sefer
  değişiklikleri kalır, bildirim yazılmaz). PATCH yalnız gerçekten bir alanı değiştirirse `manuallyModified=true`.
- Takvim: iptal edilmiş seferler de `TRIP` hücresidir; `PROJECTED` yalnız ufkun son gününden sonra, aktif
  güzergâhta, tatil olmayan günde. Planın `plannedStartTime`'ı PATCH ile temizlenemez (boş = değişmez).
- Zamanlayıcı `app.service-plan.scheduler.enabled` (verilmezse `app.notifications.scheduler.enabled`'ı izler);
  ufuk `SERVICE_PLAN_HORIZON_DAYS` (varsayılan 14).

## Sözleşme değişiklik günlüğü
| Tarih | Değişiklik | Gerekçe |
|---|---|---|
| 2026-10-15 | İlk sürüm oluşturuldu (Faz B) | Proje başlangıcı |
| 2026-10-15 | `/refresh` ve `/logout` request/response body'leri netleştirildi (`{refreshToken}`) | Backend Agent'ın uyguladığı gerçek sözleşme + Frontend Agent'ın BFF tarafında yaptığı varsayımla eşleşti, dokümana işlendi (Faz C/D) |
| 2026-10-16 | `GET /api/parent-student-links?studentId=&parentId=` eklendi | Frontend Agent Faz E'de veli-öğrenci bağlantılarını listeleyecek bir endpoint olmadığını buldu (sadece create/revoke tanımlıydı), oturum-içi geçici liste ile idare etmişti — koordinatör eksikliği giderdi, Backend Agent bir sonraki turda uygulayacak |
| 2026-10-21 | `GET /api/trips/{id}/roster` eklendi | Faz F'den kalma bilinen kapsam boşluğu: DRIVER/HOSTESS bir seferin tam yolcu listesini göremiyordu (manuel öğrenci ID girişine düşüyordu). Koordinatör onayıyla (kullanıcı talebi) eklendi — RBAC_MATRIX.md da güncellendi |
| 2026-10-20 | §11/§13'e zaten KODDA var olan ama dokümante edilmemiş `GET /api/contracts`, `GET /api/contracts/{id}`, `PATCH /api/contracts/{id}`, `POST /api/contracts/{id}/cancel`, `GET /api/payments`, `GET /api/payments/{id}` eklendi; §14-17'ye gerçek DTO alan adlarıyla response örnekleri eklendi | Faz I docs↔kod tutarlılık taraması: davranış değişmedi (bu endpoint'ler zaten test edilmiş, çalışır haldeydi), sadece dokümantasyon gerçeğe uyduruldu. Response örnekleri, Faz H'de yaşanan alan-adı-varsayımı hatasının (completedTrips/paymentCount/totalOutstanding vb. YANLIŞ varsayılmıştı) tekrarını önlemek için eklendi |
| 2026-12-01 | §1 `register-requests` şifresiz, `verify-email` şifre alır; `social-link` bilet alır; `refresh` token döndürür; ödeme idempotency anahtarı yeniden kullanımı `409`; öz-kayıtta T.C. çakışması ayırt edilmez, sözleşme onayı `409 STUDENT_TC_CONFLICT`; PATCH/PUT gövdeleri doğrulanır | Güvenlik denetimi düzeltmeleri (bkz. docs/SECURITY_FIXES.md) |
| 2026-10-23 | `/login`e `rememberMe` request alanı + `refreshTokenExpiresAt` response alanı eklendi; `register-requests`/`verify-email`/`social-login`/`social-link`/`social/**` (§1) ve yeni §18 `/api/registration-requests` (ADMIN onay akışı) eklendi | Kullanıcı talebi: profesyonel login/register deneyimi — "beni hatırla" + kayıt talebi/ADMIN onayı + sosyal giriş mimarisi. RBAC_MATRIX.md kural 1 SINIRLI güncellendi (bkz. docs/KNOWN_LIMITATIONS.md Karar Günlüğü) |
| 2026-10-24 | `/social-login`e zorunlu `X-Internal-Service-Key` header'ı eklendi (yoksa/yanlışsa `401`) | Güvenlik taraması: bu uç nokta `permitAll` olduğu için "BFF dışından çağrılamaz" varsayımı KOD TARAFINDAN ZORLANMIYORDU — herkes doğrudan çağırıp `emailVerified=true` göndererek e-posta doğrulamasını atlayabilir veya zaten bağlı bir kimliğin provider+providerUserId çiftini tahmin ederek o kullanıcı olarak giriş yapabilirdi. Davranış sözleşmesi (response şekilleri) DEĞİŞMEDİ, sadece BFF-dışı çağıranlar artık 401 alır |
| 2026-10-25 | §11'e `contract.status=PENDING_APPROVAL` + `POST /api/contracts/{id}/approve`/`/reject` eklendi; §17'ye `defaultMonthlyFee` eklendi; yeni §19 `POST /api/parents/me/student-enrollments` eklendi | Kullanıcı talebi: yeni onaylanan bir PARENT'ın dashboard'a girmeden önce ZORUNLU olarak ilk öğrencisini kendi kaydetmesi (Yerlem benzeri sihirbaz, okul-seçim adımı HARİÇ — tek firma). Hibrit model: ayrı "talep" tablosu yok, gerçek `student`/`contract` anında oluşur ama `PENDING_APPROVAL` durumuyla ADMIN onayı bekler |
| 2026-10-25 | §18 `POST /api/registration-requests/{id}/approve`: `role=PARENT` iken artık bağlı bir `parent` satırı da oluşturuluyor | Koordinatör doğrulaması sırasında (veli öz-kayıt sihirbazının gerçek bir yeni veli hesabıyla uçtan uca testinde) bulunan GERÇEK bir regresyon: kayıt talebi akışıyla onaylanan HİÇBİR veli daha önce bir `parent` satırına sahip olmuyordu (eski ADMIN iki-adımlı akışının — `POST /api/users` + `POST /api/parents` — ikinci adımı bu akışta hiç yapılmıyordu), bu yüzden `ParentService.getByUserId` her zaman 404 atıyordu — önceki hiçbir test/akış bu satırı gerektirmediği için fark edilmemişti |
| 2026-10-24 | `GET /api/routes/{id}/stops` ve `GET /api/routes/{id}/stops/{stopId}` DRIVER/HOSTESS'e açıldı (kendi atanmış route'uyla aynı scope, kapsam dışı 404); create/update/delete ADMIN-only kaldı | Kullanıcı talebi: önceden "henüz karara bağlanmamış" olarak işaretli ürün sorusu karara bağlandı — ayrıca mevcut bir frontend bug'ını (DRIVER/HOSTESS `/guzergahlar/{id}` sayfasında "Duraklar" paneli 403 ile hata veriyordu) çözdü |
| 2026-10-25 | Yeni §20 `/api/schools` (ADMIN CRUD + PARENT salt-okunur liste) eklendi; §19'daki enrollment isteğine `schoolId` zorunlu alanı, §3'e `StudentResponse.schoolId` eklendi | Kullanıcı talebi: veli öz-kayıt sihirbazına Yerlem benzeri bir "okul seç" adımı — ADMIN'in yönettiği basit bir referans listesinden (multi-tenant DEĞİL, CLAUDE.md "tek firma" kuralı korunuyor) |
| 2026-11-04 | §3: `StudentCreateRequest`/`StudentUpdateRequest`'teki serbest metin `schoolName` alanı `schoolId`'ye ÇEVRİLDİ (geçersiz id `400`; backend seçilen okulun adını `schoolName`'e senkron yazar) | Kullanıcı talebi: ADMIN'in doğrudan öğrenci oluşturma formu da §20'deki okul listesinden dropdown ile seçim yapsın (önceden bilinen sınırlama — bkz. docs/KNOWN_LIMITATIONS.md 2026-10-25 maddesi, bu turda ÇÖZÜLDÜ) |
| 2026-11-04 | §18 `POST /api/registration-requests/{id}/approve`'a opsiyonel `licenseNo` alanı eklendi; `role=HOSTESS` ve `role=DRIVER` (licenseNo verilirse) için de artık bağlı domain satırı (`hostess`/`driver`) oluşturuluyor; `role=DRIVER` + `licenseNo` boşsa `400` | Kullanıcı kararı (AskUserQuestion): bilinen sınırlama (kayıt talebiyle onaylanan DRIVER/HOSTESS için domain satırı oluşmaması, bkz. docs/KNOWN_LIMITATIONS.md 2026-10-25 maddesi) giderildi. HOSTESS'in PARENT dışında hiç ek zorunlu alanı olmadığı için otomatik oluşturma kullanıcı kararı gerektirmedi; DRIVER için licenseNo'nun zorunlu mu opsiyonel mi olacağı kullanıcıya soruldu — ZORUNLU (400) seçildi, Driver satırı hep eksiksiz oluşsun diye |
| 2026-11-18 | §9 `TripResponse` genişletildi, `plannedStartTime`, hostes çakışma kontrolü, `PATCH /api/trips/{id}`; `POST /api/trips/{id}/cancel` SADECE ADMIN; roster'a `stopPlannedTime`/`absenceNotice`/`pendingCorrectionId`; §19 ikinci çocuk başvurusu + `rejectionReason`; yeni §21–§27 (bildirim olayları, veli "servise binmeyecek" bildirimi, operasyon kayıtları/iptal talebi, yoklama düzeltme, durak değişikliği, günlük servis, makbuz/ekstre) | Kullanıcı talebi: rol bazlı günlük operasyon geliştirmeleri (V14 migration) |
| 2026-11-24 | §3 "Öğrenci hesabı bağı": `PUT/DELETE /api/students/{id}/account` (ADMIN); `GET /api/users?studentLinked=`; bağlı STUDENT hesabının rol değişikliği `409` | Sprint 3 kullanıcı talebi: STUDENT kullanıcısını öğrenci kaydına bağlayan API yoktu (Sprint 2 açık işi), seed bağı DB'den kuruyordu. Mevcut `student.user_id` + tekil indeks kullanıldı, migration gerekmedi |
| 2026-12-13 | §3 öğrenci adres alanları; §7 `StopResponse.kind/addressText/students`, `PUT /stops/order`; §8 `stopId` opsiyonel (ev durağı), `PATCH useHomeStop`; §25 seçenekler yalnız ortak duraklar (V20) | Kullanıcı kararı: her öğrencinin evi kendi durağıdır; duraklar elle tek tek tanımlanmaz, veliler başka çocukların adresini görmez |
| 2026-12-16 | §7 `Route.targetTime`, `Stop.latitude/longitude/note`, `POST /stops/merge`; §9 sefer çakışması saat aralığına göre; §9 roster `stopNote`; §26 `stopLatitude/stopLongitude/stopNote` (V22) | Kullanıcı talebi: servisler sabahçı/akşamcı değil saatle ayrılır (Toplama/Dağıtım); aynı apartman/siteden binenler ortak durak; durağa tarif notu; güzergâh admin/şoför/hostese haritada, veli canlı takipte |
| 2026-12-14 | §8 atama panosu: `GET /api/assignments/board`, `POST /api/assignments/bulk`, `POST /api/assignments/bulk-remove` (ADMIN) | Kullanıcı talebi: öğrenciler tek tabloda adresleriyle, aynı mahalledekiler yan yana, toplu seçip manuel (sürükle-bırak) servis ataması; sabah/akşam ayrı; otomatik atama ileriki sprintlere bırakıldı |
| 2026-12-13 | §5 `ownershipType` (COMPANY/RENTED_WITH_DRIVER) ve `assignedDriverId`/`removeAssignedDriver` (araç sabit şoförü), `/vehicles/mine` sabit araca düşer; §6 `GET/PUT /api/drivers/{id}/vehicles` | Kullanıcı talebi: Araçlar ve Şoförler ekranlarından araç–şoför ataması. Şirket aracında bir şoför birden çok araçta çalışabilir; şoförüyle kiralanan aracın şoförü tektir (yalnız o araçta), seferde gerekirse yedek yazılabilir. V21 migration (`vehicle.ownership_type`, `vehicle.assigned_driver_id`) |
| 2026-12-20 | §28 bildirim kategorisi/link, `read-all`, sefer/yaklaşma/yoklama/personel/yönetici bildirim olayları (V25) | Kullanıcı talebi: veliye ve şoför/hostes/admine bildirim servisi (Sprint 8) |
| 2026-12-20 | §29 Web Push (`/api/push/config`, `/api/push/subscriptions`) ve `/api/notification-preferences` (V26) | Kullanıcı talebi: bildirimler telefona da gelsin (Sprint 9) |
| 2026-12-21 | §9 sefer çakışma aralığı planlanan çıkıştan + güzergâh süresi; §10/§30 `clientEventId`/`recordedAt`, idempotent ve geç gönderilen yoklama (V27) | Sprint 10: Sprint 8 denemesinde bulunan çakışma hatası; şoför/hostes yoklaması çekmeyen yerde kaybolmasın |
| 2026-12-22 | §31 yönetici raporları: devam, dakiklik, doluluk, aylık özet; `format=csv` | Sprint 11: yönetici raporları ve Excel'e aktarma |
| 2026-12-23 | §32 ödeme hatırlatmaları, borçlu listesi; §17 ayarlara `paymentDueDay`/`reminderDaysBefore`; §13 ekstreye gecikme alanları | Sprint 12 |
| 2026-12-23 | §33 servis planı, tatil takvimi, aylık takvim, toplu sefer değişikliği/iptali; `TripResponse` + `servicePlanId`/`manuallyModified`; günlük değişiklikte yolculara bildirim | Sprint 14: kullanıcı isteği — seferleri her gün tek tek açmak yerine plan |
