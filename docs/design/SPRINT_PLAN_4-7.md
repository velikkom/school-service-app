# Sprint planı 4–7 (2026-12-17)

Kullanıcı kararı (2026-12-17): 2026-12-17 manuel testinden çıkan dört konu, verilen sırayla sprintlere
konur ve agent'larla geliştirilir. Her sprint: koordinatör sözleşmeyi (API.md / DATABASE_DESIGN.md)
günceller → Backend + Frontend agent paralel → Test agent → koordinatör tam test + Chrome kontrolü →
main'e alınır.

| Sprint | Konu | Durum |
|---|---|---|
| 4 | Okul konumu ve güzergâhın okulu | Bitti (main `4dbaa35`, 2026-12-18) |
| 5 | Şoför telefonundan gerçek GPS (HTTPS test yayını + sürekli konum gönderimi) | Bitti (main `100599a`, 2026-12-20) |
| 6 | Yarım kalan landing çalışması (`feat/landing-auth-buttons`) | Bitti (main `cb3c446`, 2026-12-20) |
| 7 | Otomatik öğrenci ataması (adrese göre güzergâh önerisi) | Bitti (2026-12-20) |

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

## Sprint 5 — Şoför telefonundan gerçek GPS

Amaç: şoför, telefonunun tarayıcısında sefer Konum sekmesini açıp paylaşımı başlattığında konum sefer
boyunca kendiliğinden ve kesintiye dayanıklı gönderilsin; telefonda HTTPS ile denenebilsin.

Kapsam:
- **API** (API.md §16 "2026-12-18"): `POST .../locations/batch` (çevrimdışı biriken noktalar, idempotent),
  `recordedAt` gelecekte olamaz, aynı `recordedAt` tekrarı yeni satır yazmaz. DB değişikliği yok.
- **Arayüz (şoför Konum sekmesi)**:
  - `getCurrentPosition` + 15 sn zamanlayıcı yerine `watchPosition`; gönderim kısıtı: son gönderimden
    ≥15 sn geçtiyse ya da ≥30 m yer değiştirdiyse (en sık 5 sn'de bir). Doğruluğu 100 m'den kötü
    noktalar atlanır (60 sn hiç iyi nokta yoksa en iyisi gönderilir).
  - Bağlantı yoksa noktalar `localStorage`'da sefer bazında kuyruklanır (en çok 500), bağlantı gelince
    toplu uçla 100'erli gönderilir. Kartta "Bekleyen n konum" görünür.
  - Ekran Uyanık Kilidi (Wake Lock) paylaşım açıkken istenir; sekme geri gelince yenilenir.
  - Paylaşım durumu sefer bazında hatırlanır; sayfa yenilenince/yeniden açılınca kendiliğinden sürer.
    Sefer bitince (409) ya da izin reddedilince durur ve hatırlanan durum silinir.
  - Sekme arka plandayken uyarı: "Ekran kapanırsa veya başka uygulamaya geçilirse gönderim durabilir."
  - Kartta son nokta doğruluğu (± m) ve son gönderim saati.
- **HTTPS test yayını** (`scripts/dev-https.ps1`, koordinatör):
  - Yerel ağ: `next dev --experimental-https` + yerel ağ IP'si için sertifika; telefona kök sertifika
    kurulumu talimatı (`docs/design/TELEFON_GPS_TEST.md`).
  - Next dev için `allowedDevOrigins` ortam değişkeninden (`DEV_ALLOWED_ORIGINS`).
  - İnternetten erişilen tünel (cloudflared vb.) uygulamayı dışarı açtığı için yalnız kullanıcı onayıyla.

Bitti tanımı: backend + frontend testleri yeşil, izole E2E yeşil; Chrome'da konum taklidiyle sürekli
gönderim, çevrimdışı kuyruk ve yeniden açılışta devam etme doğrulanır.

## Sprint 6 — Landing: Giriş / Kayıt ol ve güncel içerik

Amaç: `feat/landing-auth-buttons` dalındaki yarım iş (üst çubuk, hero ve kapanışta "Giriş" + "Kayıt ol")
bitirilsin; landing metni uygulamanın bugünkü haliyle çelişmesin. Dal: `feat/sprint6-landing` (yarım
commit main üzerine taşındı). API/DB değişikliği yok.

Kapsam:
- "Kayıt ol" düğmeleri `/kayit-talebi`'ne gider; dar ekranda üst çubuktaki "Kayıt ol" menüye taşınır.
- Çelişen metinler düzeltilir: hero notu ve SSS "Hesabım yönetici tarafından açılır" diyor; artık kayıt
  talebi → e-posta doğrulama → yönetici onayı akışı da var (bkz. landing "Kayıt talebi bırakın" bölümü).
- Konum bölümü güncellenir: veli Servisim ekranında güzergâh haritası (duraklar, okul, araç) ve şoförün
  sürekli konum paylaşımı (Sprint 4–5). Yalnız uygulamada gerçekten olan şeyler yazılır.
- Masaüstü (1440), tablet (768) ve telefon (375) genişliklerinde taşma/çakışma olmaz; mobil menü
  çalışır; düğmeler koyu zeminde okunur (WCAG AA kontrast).

Bitti tanımı: landing birim testleri ve E2E (s3-session-and-mail kök route testi) yeşil; üç genişlikte
ekran görüntüsüyle kontrol edildi.

## Sprint 7 — Otomatik öğrenci ataması (öneri + onay)

Amaç: atanmamış öğrenciler için sistem uygun güzergâhı önersin; yönetici önerileri gözden geçirip tek
tıkla atasın. Sistem kendi başına atama yapmaz.

Kapsam:
- **DB (V24)**: `student.latitude/longitude` (okul konumuyla aynı kural).
- **API** (API.md §3 ve §8 "2026-12-20"): öğrenci konumu (create/PATCH/`clearLocation`, yanıtta), atama
  panosu `hasLocation`, yeni `GET /api/assignments/suggestions` (yalnız okur). Uygulama mevcut toplu atama ucuyla.
- **Konum kaynağı**: adres metni dış bir servise (geocoding) GÖNDERİLMEZ (öğrenci adresleri kişisel veri;
  kullanıcı aksini isterse ayrı karar). Konum yöneticinin öğrenci formunda haritaya tıklamasıyla girilir;
  konum yoksa mahalle eşleşmesi kullanılır.
- **Arayüz**:
  - Öğrenci formu: okul formundaki gibi haritadan ev konumu seçme / temizleme.
  - Atama panosu: "Otomatik öner" düğmesi → öneri penceresi: atanmamış öğrenciler, önerilen güzergâh, gerekçe
    ("En yakın durak 350 m — Çamlık Sitesi kapısı" / "Aynı mahalleden 4 öğrenci"), doluluk (12/16),
    alternatif seçimi, onay kutuları; "Seçilenleri ata" → güzergâh başına `POST /bulk`, sonuç özeti
    (atlananlar gerekçesiyle). Önerisi olmayanlar notuyla ayrı listelenir.
  - Panoda konumu olmayan öğrencide küçük "Konum yok" işareti.

Bitti tanımı: backend + frontend testleri yeşil, izole E2E yeşil; Chrome'da Buca verisiyle birkaç öğrenciyi
atamadan çıkarıp önerinin onları doğru güzergâha önermesi ve onayla atanması.
