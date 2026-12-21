# Sprint 8–9 planı — Bildirim servisi

Kullanıcı talebi (2026-12-20): "önce bildirim servisi üzerinde çalışalım; hem veliye bildirim gitsin hem de
diğer iş ve işlemlerde şoför, hostes ve admine gitsin."

Mevcut durum: `/api/notifications` IN_APP bildirimleri (zil, 60 sn'de bir yenilenir) ve olay anahtarıyla
tekrar engelleme (API.md §21) var. Operasyon olaylarının bir kısmı bildirim üretiyor (saat/araç/personel
değişikliği, iptal, gecikme, talepler). Eksikler: seferin kendisi (yola çıktı, yaklaşıyor, bindi/indi),
personele veli bildirimleri, yöneticiye operasyon uyarıları ve telefona anlık bildirim.

| Sprint | Konu | Durum |
|---|---|---|
| 8 | Yeni bildirim olayları + kategori + zil iyileştirmeleri (uygulama içi) | Bitti (2026-12-20) |
| 9 | Telefona/tarayıcıya anlık bildirim (Web Push) + kullanıcı bildirim tercihleri | Bitti (branch `feat/sprint9-anlik-bildirim`, main onayı bekliyor; 2026-12-21 Chrome canlı denemesi başarılı) |

## Sprint 8 — Bildirim olayları (uygulama içi)

Sözleşme: API.md §28, veri modeli DATABASE_DESIGN V25.

- Veli (ve öğrenci hesabı): servis yola çıktı; servis durağa/eve yaklaşıyor (araç konumundan, durak
  konumu varsa, ~1 km); öğrenci bindi / indi / gelmedi (yoklama olayından).
- Şoför/hostes: veli "servise binmeyecek" bildirdi veya geri aldı; yeni sefer planlandı (sefer
  oluşturulunca); akşam 19:00'da ertesi günün seferleri hatırlatması.
- Yönetici: sefer planlanan saatten 15 dk sonra hâlâ başlamadı (personel de alır); devam eden seferde
  5 dk'dır konum gelmiyor; yeni hesap kayıt talebi.
- Her bildirime `category` ve isteğe bağlı `link` (ilgili sayfa) eklenir; zil kategori simgesi gösterir,
  bildirime tıklayınca sayfaya gider, "Tümünü okundu say" ve 30 sn yenileme.
- Tüm yeni olaylar mevcut deterministik `event_key` ile tekrar etmez; işlemle aynı transaction'da yazılır.

Bitti tanımı: backend + frontend testleri yeşil, izole E2E yeşil; Chrome'da Buca verisiyle sefer başlat →
veli zilinde "yola çıktı", sahte konumla durağa yaklaş → "yaklaşıyor", yoklamada bindi → "bindi";
veli "binmeyecek" → şoför zilinde bildirim.

## Sprint 9 — Anlık bildirim (Web Push) ve tercihler

- Tarayıcı/telefon izni ile Web Push (VAPID; anahtarlar `.env`'de, kodda değil). Android Chrome'da doğrudan,
  iPhone'da site ana ekrana eklenince (iOS 16.4+) çalışır. HTTPS gerekir (yerelde `scripts/dev-https.ps1`).
- Bildirim içeriği tarayıcının push servisinden (Google/Apple/Mozilla) uçtan uca şifreli geçer; SMS/WhatsApp
  gibi ücretli dış servis kullanılmaz.
- Kullanıcı "Bildirim ayarları"nda kategori bazında anlık bildirimi açıp kapatır; iptal gibi kritik
  bildirimler kapatılamaz. Uygulama içi zil her zaman tutulur.

Bitti tanımı: testler + E2E yeşil; telefonda (dev-https) izin verilip sefer başlatılınca telefona bildirim
düşer.
