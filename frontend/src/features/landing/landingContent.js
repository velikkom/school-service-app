/**
 * Veli landing sayfasının (/) düzenlenebilir içerik ayarları.
 *
 * İletişim: kurum adı/telefon/e-posta/adres uygulamada yalnızca ADMIN'e açık `GET /api/settings`'te tutulur;
 * herkese açık bir uç yoktur (docs/API.md §17). Bu yüzden landing'de gösterilecek iletişim bilgisi burada elle
 * girilir. Boş (null) bırakılan alan gösterilmez; hepsi boşsa yalnızca "servis firmanızla iletişime geçin"
 * yönlendirmesi görünür. Sahte/örnek bilgi YAZILMAZ.
 */
export const LANDING_CONTACT = {
  company: null,
  phone: null,
  email: null,
  address: null,
};
