"use client";

import { useId } from "react";
import { useController } from "react-hook-form";
import { Dropdown } from "primereact/dropdown";
import Field from "@/components/ui/Field";
import { WEEKDAYS, WEEKDAY_LONG, WEEKDAY_SHORT, toggleWeekday } from "@/features/service-plan/lib/weekdays";
import styles from "../style/servicePlan.module.scss";

/** Seçim alanı (Dropdown) — RHF denetimli, `Field` ile etiketli. */
export function SelectField({ control, name, label, options, required, error, placeholder = "Seçin", help, full, filter, disabled, showClear, onValueChange }) {
  const id = useId();
  const { field } = useController({ name, control });
  return (
    <Field label={label} required={required} error={error} help={help} htmlFor={id} full={full}>
      <Dropdown
        inputId={id}
        value={field.value ?? ""}
        onChange={(e) => {
          onValueChange?.(e.value ?? "", field.value ?? "");
          field.onChange(e.value ?? "");
        }}
        onBlur={field.onBlur}
        options={options}
        placeholder={placeholder}
        filter={filter}
        disabled={disabled}
        showClear={showClear}
        emptyMessage="Seçenek yok"
        emptyFilterMessage="Sonuç yok"
      />
    </Field>
  );
}

/** Hafta günü düğmeleri (aria-pressed). */
export function WeekdayToggles({ control, name, error }) {
  const { field } = useController({ name, control });
  const value = field.value ?? [];
  const labelId = useId();
  return (
    <Field label="Günler" required error={error} full help="Varsayılan Pazartesi–Cuma">
      <div className={styles.weekdays} role="group" aria-labelledby={labelId}>
        <span id={labelId} className="sr-only">
          Seferin yapılacağı günler
        </span>
        {WEEKDAYS.map((d) => {
          const on = value.includes(d);
          return (
            <button
              key={d}
              type="button"
              aria-pressed={on}
              aria-label={WEEKDAY_LONG[d]}
              className={`${styles.weekday} ${on ? styles.weekdayOn : ""}`}
              onClick={() => field.onChange(toggleWeekday(value, d))}
            >
              {WEEKDAY_SHORT[d]}
            </button>
          );
        })}
      </div>
    </Field>
  );
}
