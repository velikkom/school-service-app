# Veli landing prototipi (bağımsız)

> **2026-12-10:** Bu prototip uygulamaya taşındı: oturumsuz `/` adresi artık bu sayfayı gösterir
> (`frontend/src/features/landing/`). Bu klasör tasarım kaynağı olarak saklanır; `review/` ekran görüntüleri depoya alınmadı.
> Uygulamadaki sürümde kayıt talebi metni güncel akışa göre düzeltildi (şifre talep formunda değil, doğrulama bağlantısında belirlenir).

`index.html` dosyasını tarayıcıda doğrudan açın. Next.js rotalarına, giriş akışına, backend'e ve veritabanına dokunulmadı.

- **Veli girişi** bağlantıları sahte form açmaz; yerel frontend'in mevcut `/login` sayfasına gider. Sayfa açılınca
  `localhost:3000` ve `localhost:3101` yoklanır, yanıt veren kullanılır (hiçbiri yoksa 3000). Elle seçmek için:
  `index.html?frontend=http://localhost:3101` (yalnız localhost kabul edilir). Kapalı porta yapılan yoklama tarayıcı
  konsolunda bir `ERR_CONNECTION_REFUSED` satırı bırakır; beklenen davranıştır.
- Görsel `assets/hero-morning.svg` bu sayfa için çizilmiş illüstrasyondur; gerçek kişi, isim, okul logosu veya plaka içermez.
- Telefon önizlemesindeki kayıtlar örnektir ve "Örnek servis kaydı" etiketiyle işaretlidir. Animasyon önizleme görünür
  alana girince bir kez oynar; `prefers-reduced-motion: reduce` ise iki kayıt baştan sabit ve görünürdür.

## Gerçek uygulamadan referans alınanlar (main 8a8d399)

| Prototipte | Kaynak |
|---|---|
| "Bugünkü Servis", "Yoklama Geçmişi", "Ödemeler ve Ekstre" ekran adları | `frontend/src/lib/rbac/menus.js` (PARENT menüsü) |
| "Gidiş (sabah)", "Bindi", "İndi", "Biniş", "İniş" etiketleri ve tonları (bindi = yeşil/ok, indi = mavi/info) | `frontend/src/lib/formatting/labels.js` |
| Kart yapısı: yön rozeti, durak adı, "durakta planlanan saat", yoklama durumu rozeti | `features/daily-service/components/ServiceCard.jsx` |
| Saatli biniş/iniş kayıtları, tarih aralığı, "İnceleme iste" | `features/attendance/components/AttendanceHistoryScreen.jsx` |
| Çocuk seçici, "Servise binmeyecek" bildirimi | `features/daily-service/components/DailyServiceScreen.jsx`, `AbsenceNoticeDialog.jsx` |
| Giriş: e-posta + şifre, "Şifremi unuttum", "Kayıt talebi bırakın", pasif hesap / çok fazla deneme mesajları | `features/auth/components/LoginForm.jsx` |
| Şifre sıfırlama metni ("Bu adrese kayıtlı bir hesap varsa … Bağlantı sınırlı süre geçerlidir.") | `features/auth/components/PublicAuthForms.jsx`, `docs/API.md` §auth |
| Kayıt talebi: e-posta doğrulaması → kurum yöneticisi onayı | `app/(public)/kayit-talebi/page.jsx` |

Uygulamada saatler `07:42` biçiminde gösterilir; prototipte brief'teki `07.42` yazımı kullanıldı.
"Servis yoldayken" bölümü `components/ui/LocationPanel.jsx`, `features/tracking/hooks/useLatestLocation.js` (15 sn yenileme),
`features/trips/components/LocationTab.jsx` (şoför paylaşımı 15 sn) ve `docs/API.md` §16 (`isOffline` > 90 sn → "Bağlantı yok")
üzerine kuruldu: uygulamadaki gibi işaret ortada, harita yerine şematik ızgara; varış saati, rota izi veya anlık bildirim
vaadi yok. Önizleme hızlandırılmıştır ve "Örnek konum görünümü" etiketlidir. Güvenlik garantisi vaadi eklenmedi.

`review/` klasörü: 1440/390/360 px tam sayfa görüntüleri, animasyon kayıtları (`.webm`), menü/SSS odak görüntüleri ve
giriş bağlantısının açtığı gerçek `/login` sayfası.

## Eklenen bölümler (3. tur)

| Bölüm | Kaynak |
|---|---|
| Yoklama Geçmişi önizlemesi: tarih aralığı, gün başına durum rozeti, saatli Biniş/İniş, "İnceleme iste" | `features/attendance/components/AttendanceHistoryScreen.jsx` |
| Ödemeler ve Ekstre: Sözleşme özeti (Aylık ücret, İndirim, Dönem, Güncel bakiye), Tahakkuklar, Ödemeler + Makbuz, "Ekstreyi aç / yazdır", "Ödemeler kurum tarafından kaydedilir" | `features/family/components/FamilyFinanceScreen.jsx`, `lib/formatting/labels.js` (Havale/EFT) |
| Kayıt talebi adımları: ad/soyad/e-posta/şifre → e-posta doğrulama (24 saat) → yönetici onayı → öğrenci ekleme | `PublicAuthForms.jsx` (RegisterRequestForm), `docs/API.md` §1, §18, §19 |
| Servis ekibi: yönetici, şoför ve hostes aynı `/login`'i kullanır; rol açıklamaları giriş ekranındaki metinlerle aynı | `features/auth/components/AuthLayout.jsx`, `lib/rbac/access.js` |
| İletişim: **yer tutucu**. Kurum adı/adres/telefon yalnız ADMIN'e açık `GET /api/settings`'te; herkese açık uç yok | `docs/API.md` §17 |

Önizlemelerde tutar gösterilmez ("— TL"); tarihler ve saatler örnektir.
