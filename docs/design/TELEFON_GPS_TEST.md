# Şoför telefonundan gerçek GPS denemesi (Sprint 5)

Telefon tarayıcısı konumu yalnızca güvenli bağlantıda (HTTPS) verir. `http://192.168.x.x:3000` ile açılan
sayfada "Konum için güvenli bağlantı (HTTPS) gerekir" uyarısı çıkar. Bu belge, uygulamayı yerel ağda HTTPS
ile açıp şoför telefonundan denemeyi anlatır. Uygulama internete açılmaz; telefon ve bilgisayar aynı
Wi-Fi'da olmalıdır.

## Bir kerelik hazırlık (bilgisayar)

1. mkcert kurun:

   ```powershell
   winget install FiloSottile.mkcert
   ```

2. Yerel sertifika otoritesini oluşturun (Windows güven deposuna eklenir, yönetici onayı ister):

   ```powershell
   mkcert -install
   ```

3. Windows Güvenlik Duvarı'nda 3443 portuna gelen bağlantıya izin verin (yalnız Özel ağ için):

   ```powershell
   New-NetFirewallRule -DisplayName "ServisFlow HTTPS test" -Direction Inbound -Protocol TCP -LocalPort 3443 -Profile Private -Action Allow
   ```

   Denemeler bitince kuralı kaldırın:

   ```powershell
   Remove-NetFirewallRule -DisplayName "ServisFlow HTTPS test"
   ```

## Bir kerelik hazırlık (telefon)

Bilgisayarın sertifika otoritesini telefona tanıtmak gerekir; yoksa tarayıcı sertifika uyarısı verir ve
konum izni çalışmayabilir.

1. Kök sertifikanın yerini bulun: `mkcert -CAROOT` klasöründeki `rootCA.pem`.
2. Dosyayı telefona aktarın (USB, kendinize e-posta vb.). **Yalnız `rootCA.pem`**; `rootCA-key.pem`
   dosyasını asla paylaşmayın.
3. Kurulum:
   - **Android:** Ayarlar → Güvenlik → Şifreleme ve kimlik bilgileri → Sertifika yükle → CA sertifikası →
     `rootCA.pem`. (Menü adları markaya göre değişir; ayarlarda "sertifika" diye arayın.)
   - **iPhone:** Dosyayı açın → Ayarlar'da "Profil indirildi" → Yükle. Sonra Ayarlar → Genel → Hakkında →
     Sertifika Güven Ayarları → mkcert sertifikası için tam güveni açın.

Denemeler bitince sertifikayı telefondan kaldırabilirsiniz.

## Her denemede

1. Backend'i başlatın: `powershell -ExecutionPolicy Bypass -File scripts\start-backend.ps1`
2. HTTPS frontend'i başlatın:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\dev-https.ps1
   ```

   Betik ekrana `https://<IP>:3443` adresini yazar. Bilgisayarda birden çok ağ bağdaştırıcısı varsa doğru
   IP'yi `-Ip 192.168.1.20` ile verin (`ipconfig` → Wi-Fi bağdaştırıcısının IPv4 adresi).
3. Telefonda bu adresi açın, şoför hesabıyla girin (test hesapları: `C:\programs\_verify\seed\TEST_HESAPLARI.md`).
4. Bugünkü seferi başlatın → **Konum** sekmesi → **Paylaşımı başlat** → tarayıcının konum iznini verin.
5. Paylaşım sırasında ekranı açık ve tarayıcıyı önde tutun. Uygulama ekranı açık tutmayı ister (Wake Lock);
   başka uygulamaya geçilirse veya ekran kilitlenirse tarayıcı konumu durdurabilir.
6. Bilgisayarda admin **Canlı Konum** veya veli **Servisim** ekranından aracın hareket ettiğini izleyin.

## Bağlantı kopunca ne olur

Mobil veri/Wi-Fi giderse noktalar telefonda biriktirilir ("Bekleyen n konum"). Bağlantı gelince tek
seferde gönderilir; veli haritası son noktaya atlar. Sayfa yenilenirse ya da tarayıcı yeniden açılırsa
paylaşım o sefer için kendiliğinden devam eder. Sefer bitince paylaşım durur.

## Sınırlar

- Tarayıcı uygulaması arka planda konum gönderemez; bu, yerel uygulama (Android/iOS) olmadan aşılamaz.
- İnternetten erişilen bir tünel (cloudflared, ngrok) sertifika kurulumunu gereksiz kılar ama test
  ortamını internete açar; yalnız kullanıcı onayıyla ve güçlü parolalarla kullanılmalıdır.
