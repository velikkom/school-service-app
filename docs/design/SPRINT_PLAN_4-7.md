# Sprint planı 4–7 (2026-12-17)

Kullanıcı kararı (2026-12-17): 2026-12-17 manuel testinden çıkan dört konu, verilen sırayla sprintlere
konur ve agent'larla geliştirilir. Her sprint: koordinatör sözleşmeyi (API.md / DATABASE_DESIGN.md)
günceller → Backend + Frontend agent paralel → Test agent → koordinatör tam test + Chrome kontrolü →
main'e alınır.

| Sprint | Konu | Durum |
|---|---|---|
| 4 | Okul konumu ve güzergâhın okulu | Devam ediyor |
| 5 | Şoför telefonundan gerçek GPS (HTTPS test yayını + sürekli konum gönderimi) | Bekliyor |
| 6 | Yarım kalan landing çalışması (`feat/landing-auth-buttons`) | Bekliyor |
| 7 | Otomatik öğrenci ataması (adrese göre güzergâh önerisi) | Bekliyor |

## Sprint 4 — Okul konumu

Amaç: okul haritada görünsün; Toplama rotası okulda biter, Dağıtım okuldan başlar; "Konuma göre
sırala" okula göre sıralasın.

Kapsam:
- **DB (V23)**: `school.latitude/longitude` (numeric(9,6), ikisi birlikte ya da ikisi de null);
  `route.school_id` (nullable FK → school).
- **API** (bkz. API.md §7, §20, §26 "2026-12-17 (V23)"):
  - Okul create/PATCH `latitude`, `longitude`; PATCH `clearLocation`. `SchoolResponse` + koordinatlar.
  - Güzergâh create/PATCH `schoolId`; PATCH `clearSchool`. `RouteResponse` + `schoolId`, `schoolName`,
    `schoolLatitude`, `schoolLongitude`.
  - Günlük servis (§26) yanıtına `schoolName`, `schoolLatitude`, `schoolLongitude`.
- **Arayüz**:
  - Okullar formu: haritaya tıklayarak / iğneyi sürükleyerek okul konumu, konumu temizleme.
  - Güzergâh formu: okul seçimi (isteğe bağlı). Güzergâh detayında okul bilgisi.
  - Haritalar (admin güzergâh detayı, şoför/hostes sefer Konum sekmesi, veli/öğrenci Servisim):
    okul ayrı bir okul ikonuyla gösterilir; Toplamada çizgi son duraktan okula, Dağıtımda okuldan ilk
    durağa uzar.
  - "Konuma göre sırala": güzergâhın okulunun konumu varsa Toplamada yol okulda biter, Dağıtımda
    okuldan başlar (ilk durak sabit kuralı yalnız okul konumu yokken geçerli).

Bitti tanımı: backend + frontend testleri yeşil, izole E2E yeşil, Chrome'da Buca güzergâhında okul
görünür ve sıralama okula göre yapılır.

## Sprint 5–7

Ayrıntılar sprint başlarken bu dosyaya eklenir.
