"use client";

import { forwardRef } from "react";
import { InputText } from "primereact/inputtext";
import { formatPhoneInput, PHONE_PLACEHOLDER } from "@/lib/formatting/phone";

/** İmleçten önceki rakam sayısını koruyarak imleci yeni biçimli metinde yeniden konumlar. */
function caretAfterDigits(text, digitCount) {
  if (digitCount <= 0) return text.startsWith("+") ? Math.min(text.length, 1) : 0;
  let seen = 0;
  for (let i = 0; i < text.length; i += 1) {
    if (/\d/.test(text[i])) {
      seen += 1;
      if (seen === digitCount) return i + 1;
    }
  }
  return text.length;
}

/**
 * Türkiye telefon girişi: yazarken `0 5XX XXX XX XX` (veya `+90 5XX XXX XX XX`) biçimine çevirir.
 * React Hook Form `register(...)` çıktısıyla doğrudan kullanılır: <PhoneInput {...register("phone")} />
 */
const PhoneInput = forwardRef(function PhoneInput({ onChange, placeholder, ...rest }, ref) {
  const handleChange = (e) => {
    const el = e.target;
    let before = el.value;
    let caret = el.selectionStart ?? before.length;
    let next = formatPhoneInput(before);
    // Geri silme yalnızca bir boşluğu sildiyse biçimlendirici onu geri koyar ve imleç takılır:
    // bu durumda boşluktan önceki rakam silinir.
    if (e.nativeEvent?.inputType === "deleteContentBackward" && next.length > before.length && caret > 0) {
      const head = before.slice(0, caret).replace(/\d(\D*)$/, "$1");
      before = head + before.slice(caret);
      caret = head.length;
      next = formatPhoneInput(before);
    }
    const digitsBeforeCaret = before.slice(0, caret).replace(/\D/g, "").length;
    if (next !== el.value) {
      el.value = next;
      // Otomatik eklenen baştaki 0 / +90 imleçten önceki rakam sayısını bir artırabilir.
      const added = next.replace(/\D/g, "").length - before.replace(/\D/g, "").length;
      const pos = caret >= before.length ? next.length : caretAfterDigits(next, digitsBeforeCaret + Math.max(0, added));
      try {
        el.setSelectionRange(pos, pos);
      } catch {
        /* type="tel" dışı girişlerde seçim desteklenmeyebilir */
      }
    }
    onChange?.(e);
  };

  return (
    <InputText
      ref={ref}
      type="tel"
      inputMode="tel"
      autoComplete="off"
      placeholder={placeholder ?? PHONE_PLACEHOLDER}
      {...rest}
      onChange={handleChange}
    />
  );
});

export default PhoneInput;
