import { z } from "zod";

/**
 * Türkiye telefon numarası kuralı (cep ve sabit hat) — backend `common/validation/TrPhone` ile aynı kural:
 * baştaki `0` veya `+90` hariç 10 hane. Yurt içi gösterim `0 5XX XXX XX XX`, uluslararası `+90 5XX XXX XX XX`
 * (baştaki 0 atılır). Bloklar arasında yalnızca boşluk kullanılır (tire/nokta yok).
 * Sunucu numarayı `0XXXXXXXXXX` olarak saklar; ekranda her zaman `formatPhone` ile gösterilir.
 */
export const PHONE_MESSAGE = "Telefon 0 veya +90 hariç 10 hane olmalıdır (ör. 0 5XX XXX XX XX).";
export const PHONE_PLACEHOLDER = "0 5XX XXX XX XX";
/** "+90 " (4) + 10 hane + 4 boşluk = 18 karakter (yurt içi biçim 15). */
export const PHONE_MAX_LENGTH = 18;

/** 10 haneli ulusal numarayı 3-3-2-2 bloklarına böler (eksik haneler için de çalışır). */
function groupNational(d) {
  return [d.slice(0, 3), d.slice(3, 6), d.slice(6, 8), d.slice(8, 10)].filter(Boolean).join(" ");
}

/** Geçerli bir numaranın 10 haneli ulusal kısmı; kural dışıysa `null`. */
export function nationalDigits(value) {
  if (value == null) return null;
  let s = String(value).trim().replace(/[\s\-.()]/g, "");
  if (s.startsWith("+90")) s = s.slice(3);
  else if (s.startsWith("0090")) s = s.slice(4);
  else if (s.length === 12 && s.startsWith("90")) s = s.slice(2);
  else if (s.length === 11 && s.startsWith("0")) s = s.slice(1);
  return /^[1-9]\d{9}$/.test(s) ? s : null;
}

/** Boş değer geçerlidir (isteğe bağlı alanlar). */
export function isValidPhone(value) {
  return value == null || String(value).trim() === "" || nationalDigits(value) !== null;
}

/** Gösterim: geçerli numara `0 532 123 45 67`; kural dışı eski değer olduğu gibi; boş → `fallback`. */
export function formatPhone(value, fallback = "—") {
  if (value == null || String(value).trim() === "") return fallback;
  const n = nationalDigits(value);
  return n ? `0 ${groupNational(n)}` : String(value);
}

/** Form varsayılanı için: geçerli numarayı biçimlendirir, boşsa "" döner. */
export function phoneFormValue(value) {
  return formatPhone(value, "");
}

/**
 * Yazarken biçimlendirme. `+` ile başlayan giriş `+90 5XX XXX XX XX`, diğerleri `0 5XX XXX XX XX` olur;
 * yurt içi girişte baştaki 0 yazılmamışsa eklenir, fazla haneler atılır.
 */
export function formatPhoneInput(raw) {
  const value = String(raw ?? "");
  const trimmed = value.trimStart();
  if (trimmed === "") return "";
  const digits = trimmed.replace(/\D/g, "");

  if (trimmed.startsWith("+") || digits.startsWith("0090")) {
    let rest = digits.startsWith("0090") ? digits.slice(4) : digits;
    if (rest.length < 2) return `+${rest}`; // "+" veya "+9" yazılıyor
    if (!rest.startsWith("90")) rest = `90${rest.replace(/^0+/, "")}`;
    const national = rest.slice(2).replace(/^0+/, "").slice(0, 10);
    return national ? `+90 ${groupNational(national)}` : "+90";
  }

  if (digits === "") return "";
  // 12 hane "90..." yapıştırıldıysa uluslararası biçim.
  if (digits.length >= 12 && digits.startsWith("90")) return `+90 ${groupNational(digits.slice(2, 12))}`;
  const national = digits.replace(/^0+/, "").slice(0, 10);
  return national ? `0 ${groupNational(national)}` : "0";
}

/** İsteğe bağlı telefon alanı (zod). */
export const phoneSchema = z.string().trim().refine(isValidPhone, PHONE_MESSAGE);

/** Zorunlu telefon alanı (zod). */
export function requiredPhoneSchema(requiredMessage = "Telefon zorunludur.") {
  return z.string().trim().min(1, requiredMessage).refine(isValidPhone, PHONE_MESSAGE);
}
