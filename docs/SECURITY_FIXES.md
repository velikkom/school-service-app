# Güvenlik düzeltmeleri — özet (2026-12)

Bu doküman, 2026-12 güvenlik incelemesinden sonra yapılan düzeltmelerin yayımlanabilir özetidir.
Bulguların yeniden üretim adımları, kanıtları ve ayrıntılı analizi bu depoda tutulmaz; o kayıtlar
proje sahibinde, depo dışında saklanır. İşletim ve yapılandırma notları için `docs/SECURITY.md`
("2026-12 güvenlik düzeltmeleri — işletim notları") bölümüne bakın.

## Kapsam

| ID | Öncelik | Alan | Düzeltme (yeni davranış) |
|---|---|---|---|
| K-1 | Kritik | Sır yönetimi | Örnek, zayıf veya kısa sırlarla uygulama açılmaz (JWT, şifreleme, servis anahtarı, DB şifresi, ilk ADMIN şifresi). |
| Y-1 | Yüksek | Kayıt akışı | Kayıt parolası talep sırasında değil, e-posta sahipliği doğrulanırken belirlenir; aynı e-posta için tek açık talep. |
| Y-2 | Yüksek | Hız sınırlama | Sayaçlar uç bazında ayrıldı; istemci IP'si yalnızca güvenilen BFF üzerinden kabul edilir; bellek sınırlı yapı. |
| Y-3 | Yüksek | Yoklama | Personel yalnızca seferin listesindeki öğrenciler için ve yalnızca devam eden seferde kayıt yapabilir. |
| O-1 | Orta | BFF | Oturum öncesi POST uçlarında Origin/Sec-Fetch-Site ve JSON içerik tipi kontrolü. |
| O-2 | Orta | BFF | Çerez/CSRF imza sırrı production'da zorunlu; sabit geri dönüş değeri yok. |
| O-3 | Orta | Sosyal hesap bağlama | Bağlama yalnızca BFF'in OAuth akışından gelen tek kullanımlık, kısa ömürlü bir biletle yapılır. |
| O-4 | Orta | Yapılandırma | Varsayılan profil `prod`; Swagger varsayılan kapalı; backend ve Compose portları yalnızca `127.0.0.1`. |
| O-5 | Orta | Tarayıcı güvenliği | Tüm sayfalarda CSP, `frame-ancestors 'none'`, `X-Frame-Options`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`, COOP; HSTS production'da; BFF/API yanıtlarında `Cache-Control: no-store`. |
| D-1 | Düşük | Kişisel veri | Öz-kayıtta T.C. no çakışması kullanıcıya ayırt edilebilir bir yanıt vermez; ADMIN incelemesine düşer. |
| D-2 | Düşük | Girdi doğrulama | Tüm güncelleme gövdeleri doğrulanır. |
| D-3 | Düşük | Parola politikası | Uzunluk alt/üst sınırı ve yaygın zayıf parola kontrolü. |
| D-4 | Düşük | Kullanıcı sayımı | Giriş yanıt süresi hesabın varlığına göre farklılaşmaz. |
| D-5 | Düşük | Oturum | Çıkış, parola/rol/aktiflik değişikliği ve öğrenci hesap bağı kaldırıldığında açık oturumlar hemen düşer; refresh token rotasyonu ve yeniden kullanım tespiti. |
| D-6 | Düşük | Loglama | Loglarda T.C. no ve diğer kişisel veriler maskelenir. |
| D-7 | Düşük | Kişisel veri | T.C. no ve sağlık notu veritabanında uygulama katmanında şifreli (AES-256-GCM); tekillik için kör indeks. |
| D-8 | Düşük | Denetim | Ödeme iptali, rol/aktiflik değişikliği, kayıt onay/red ve sözleşme işlemleri denetim kaydına yazılır. |
| D-9 | Düşük | Bağımlılık | Geliştirme bağımlılığı `cross-spawn` 7.1.2'ye yükseltildi (yalnızca eslint araç zinciri). |
| S-2 | — | Ödeme | Aynı idempotency anahtarı farklı içerikle yeniden kullanılırsa istek reddedilir. |
| S-3 | — | Önbellek | Oturum gerektiren sayfalar statik prerender edilmez; HTML yanıtı `private, no-store` döner. |

## Veritabanı migration'ları

| Sürüm | Tür | Amaç |
|---|---|---|
| V15 | SQL | Oturum sürümü ve refresh token ailesi; kayıt talebi geçişi; sosyal bağlama bileti tablosu |
| V16 | SQL | Şifreli alanlar için kolon genişletme, kör indeks kolonları ve indeksler |
| V17 | Java | Mevcut T.C. no ve sağlık notlarını şifreler, kör indeksi doldurur (idempotent) |
| V18 | SQL | Ödeme iptalini yapan kullanıcının saklanması |

Yükseltmeden önce: yeni sırları (`DATA_ENCRYPTION_KEY` dahil) üretip ortamda tanımlayın ve
veritabanının yedeğini alın. `DATA_ENCRYPTION_KEY` kaybolursa şifreli alanlar okunamaz; anahtarı
kasada yedekleyin. Ayrıntılar: `docs/SECURITY.md`.

## Doğrulama

- Backend test paketi (Testcontainers PostgreSQL), frontend birim testleri, lint, production build ve
  izole Playwright paketi bu değişikliklerle çalıştırıldı ve geçti.
- V14 seviyesindeki bir veritabanı kopyasında V15–V18 provası yapıldı: kayıt sayıları korundu, hassas
  alanlar şifreli saklandı ve aynı anahtarla yeniden başlatıldığında uygulamadan doğru okundu.

## Açık kalan işler

- Backend bağımlılık yükseltmesi (Spring Boot 3.3.x hattı) ayrı bir iş olarak planlanmıştır.
- Üretim dağıtım yapılandırmasının (ters proxy, TLS, sır yönetimi) doğrulanması bekliyor.
- Next.js satır içi betikleri nedeniyle CSP `script-src 'unsafe-inline'` içerir; nonce tabanlı CSP ayrı
  bir çalışmadır.
