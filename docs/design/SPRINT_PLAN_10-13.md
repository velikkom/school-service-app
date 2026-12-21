# Sprint 10–13 planı — Saha, rapor, tahsilat, bakım

Kullanıcı kararı (2026-12-21): canlıya geçiş (sunucu, alan adı, HTTPS, yedekleme) ileriki sprintlere
bırakıldı; "sen planla ve yap". Bu dört sprint canlı sunucu gerektirmez; hepsi yerelde test edilir.

| Sprint | Konu | Durum |
|---|---|---|
| 10 | Sefer saati çakışma düzeltmesi + yoklamanın bağlantı yokken çalışması | Bitti (branch `feat/sprint10-saha-dayanikliligi`, main onayı bekliyor; 2026-12-21) |
| 11 | Yönetici raporları (devam, dakiklik, doluluk, aylık özet, Excel) | Bekliyor |
| 12 | Ödeme hatırlatmaları (vade günü, yaklaşan/geciken aidat bildirimi, borçlu listesi) | Bekliyor |
| 13 | Teknik borçlar ve bakım (bilinen kırılgan noktalar, bağımlılık güncellemeleri) | Bekliyor |

Canlıya geçiş (Docker üretim imajları, Caddy + HTTPS, yedek/geri yükleme, kurulum rehberi) bu plandan
sonra, kullanıcı sunucu/alan adı kararını verdiğinde yapılır.

Her sprintte düzen aynı: sözleşme önce docs'a (API/DB/RBAC), sonra backend ve frontend agent'ları paralel,
test agent'ı, koordinatörün kendi tam test + izole E2E + Chrome denemesi, dal push'u, main için kullanıcı onayı.

## Sprint 10 — Saha dayanıklılığı

Sözleşme: API.md §9 (çakışma aralığı, 2026-12-21) ve §30, veri modeli DATABASE_DESIGN V27.

1. **Sefer saati çakışması.** Sprint 8 denemesinde bulundu: 16:00'ya planlanan bir Toplama seferi, aralığı
   "durak saatleri + planlanan çıkış"ın en erkeni–en geçi olarak hesaplandığı için 07:00–16:00'ı kapatıp aynı
   personelin o gün başka sefer almasını engelliyordu. Yeni kural: planlanan çıkış varsa aralık
   `[çıkış, çıkış + güzergâh süresi]`; süre = güzergâh saatlerinin (durak saatleri + hedef saat) en geçi − en
   erkeni, saat bilgisi yoksa 60 dk. Planlanan çıkış yoksa eskisi gibi güzergâh saatleri.
2. **Yoklama bağlantı yokken.** Şoför/hostes yolda çekmeyen yerlerden geçiyor. Biniş/iniş/gelmedi kaydı
   telefonda sıraya alınır, ekranda hemen işaretlenir ("telefonda bekliyor"), bağlantı gelince sırasıyla
   otomatik gönderilir. Konum için Sprint 5'te kurulan kuyruk zaten var; ikisinin bekleyen sayısı tek bir
   şeritte gösterilir. Tekrar gönderimde çift kayıt oluşmaz (istemci kayıt kimliği), kaydın gerçek saati
   korunur, sefer kapanmış olsa da 12 saat içinde gelen bekleyen kayıt kabul edilir.
   Sınır: sayfa kapatılıp çekmeyen yerde yeniden açılırsa uygulama açılmaz (çevrimdışı sayfa önbelleği canlıya
   geçişte ele alınır); bekleyen kayıtlar telefonda kalır ve uygulama bağlantıyla açılınca gönderilir.

Bitti tanımı: testler + E2E yeşil; Chrome'da 16:00'lık Toplama seferi olan şoföre aynı gün 07:00 seferi
açılabiliyor; şoför ekranında ağ kapatılıp 2 biniş işaretlenince "2 kayıt telefonda bekliyor" görünüyor, ağ
açılınca kayıtlar gidiyor, veliye bildirim düşüyor, tekrar gönderimde çift kayıt yok.

## Sprint 11 — Yönetici raporları

Mevcut: `/api/reports/operations/daily-summary`, tahsilat ve alacak özetleri. Eklenecekler:
- Öğrenci bazında devam/devamsızlık (tarih aralığı, okul/güzergâh filtresi, devamsızlık oranı yüksekler üstte).
- Sefer dakikliği: planlanan çıkışa göre başlama gecikmesi, iptal sayıları, güzergâh/şoför bazında.
- Araç doluluğu: güzergâh başına atanmış öğrenci / kapasite, gün gün binen sayısı.
- Aylık özet (operasyon + tahsilat tek sayfada) ve tüm tablolarda Excel (CSV/XLSX) dışa aktarma.

## Sprint 12 — Ödeme hatırlatmaları

- Firma ayarına "aidat son ödeme günü" (ayın X'i) eklenir.
- Son günden 3 gün önce borcu olan veliye "Aidat hatırlatması", son gün geçince "Ödeme gecikti" bildirimi
  (REMINDER kategorisi, uygulama içi + telefona; tekrar etmez).
- Yönetici için borçlu veliler listesi (gecikme gün sayısı, tutar) ve tek tıkla hatırlatma gönderme.

## Sprint 13 — Teknik borçlar ve bakım

- `ContractRepository.findOverlappingActive` `endDate=null` kırılganlığı (servis katmanı bypass'ı yerine
  sorgunun kendisi doğru).
- Bilinen küçük tutarsızlıklar (docs/KNOWN_LIMITATIONS.md taraması), bağımlılıkların güvenli sürümlere
  güncellenmesi, yavaş test/E2E adımlarının hızlandırılması.
