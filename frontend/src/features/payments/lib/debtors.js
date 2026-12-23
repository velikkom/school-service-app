// Borçlu veliler / ödeme hatırlatmaları (API §32) için saf yardımcılar — React içermez, birim testlenebilir.
// Alan adı kayması olursa yalnız `normalizeDebtors` / `normalizeReminderResult` düzeltilir.
import { toQueryString } from "@/lib/http/queryString";

export const DEBTORS_PATH = "/billing/debtors";
export const DEBTOR_REMINDERS_PATH = "/billing/debtors/reminders";
/** §32: tek istekte en çok 200 öğrenci. */
export const MAX_REMINDER_BATCH = 200;
/** Gecikme tonu eşiği: 1–15 gün uyarı, > 15 gün tehlike. */
export const OVERDUE_WARN_MAX_DAYS = 15;

/** Atlanma nedeni → Türkçe (POST /reminders `skipped[].reason`). */
export const SKIP_REASON_LABELS = {
  NO_DEBT: "borcu yok",
  NO_PARENT: "velisi yok",
  ALREADY_SENT_TODAY: "bugün zaten hatırlatıldı",
  NOT_FOUND: "bulunamadı",
};

export function skipReasonLabel(reason) {
  return SKIP_REASON_LABELS[reason] ?? "gönderilemedi";
}

function toNumber(value) {
  if (value === null || value === undefined || value === "") return null;
  const n = typeof value === "number" ? value : Number(value);
  return Number.isFinite(n) ? n : null;
}

/** Gecikme tonu: null → "none" (hesaplanmıyor), 0 → "neutral", 1–15 → "warn", > 15 → "danger". */
export function overdueTone(daysOverdue) {
  const n = toNumber(daysOverdue);
  if (n === null) return "none";
  if (n <= 0) return "neutral";
  if (n <= OVERDUE_WARN_MAX_DAYS) return "warn";
  return "danger";
}

/** Gecikme metni (renkten bağımsız okunur). */
export function overdueLabel(daysOverdue) {
  const n = toNumber(daysOverdue);
  if (n === null) return "Hesaplanmıyor";
  if (n <= 0) return "Gecikme yok";
  return `${n} gün`;
}

/** Ekran okuyucu için ton açıklaması. */
export function overdueToneText(daysOverdue) {
  return { none: "son ödeme günü tanımlı değil", neutral: "gecikmede değil", warn: "gecikmede", danger: "uzun süredir gecikmede" }[overdueTone(daysOverdue)];
}

/**
 * Liste isteği yolu: yalnız §32 parametreleri; boşlar atılır, `minDaysOverdue` negatif/geçersizse gönderilmez.
 * @returns {string} örn. "/billing/debtors?minDaysOverdue=10&q=ali&format=csv"
 */
export function buildDebtorsPath(params = {}, format) {
  const min = toNumber(params.minDaysOverdue);
  const picked = {
    minDaysOverdue: min !== null && min >= 0 ? Math.floor(min) : undefined,
    schoolId: params.schoolId,
    q: typeof params.q === "string" ? params.q.trim() : params.q,
  };
  if (format) picked.format = format;
  return `${DEBTORS_PATH}${toQueryString(picked)}`;
}

/** CSV'de Content-Disposition yoksa kullanılacak ad (§32). */
export function debtorsCsvFallbackName(todayIso) {
  return `borclu-veliler-${todayIso ?? ""}.csv`;
}

function normalizeParent(p) {
  return {
    parentId: p?.parentId ?? p?.id ?? null,
    fullName: p?.fullName ?? p?.name ?? "",
    phone: p?.phone ?? null,
  };
}

function normalizeRow(r) {
  const unpaid = Array.isArray(r?.unpaidPeriods) ? r.unpaidPeriods.filter(Boolean) : [];
  const days = toNumber(r?.daysOverdue);
  return {
    studentId: r?.studentId ?? r?.id ?? null,
    fullName: r?.fullName ?? r?.studentName ?? "",
    schoolName: r?.schoolName ?? null,
    parents: Array.isArray(r?.parents) ? r.parents.map(normalizeParent) : [],
    balance: r?.balance ?? "0.00",
    overdueAmount: r?.overdueAmount ?? "0.00",
    unpaidPeriods: unpaid,
    oldestUnpaidPeriod: r?.oldestUnpaidPeriod ?? unpaid[0] ?? null,
    dueDate: r?.dueDate ?? null,
    daysOverdue: days,
    lastReminderAt: r?.lastReminderAt ?? null,
    // DataTable sıralaması için sayısal kopyalar (tutarlar API'de metin).
    balanceValue: toNumber(r?.balance) ?? 0,
    overdueValue: toNumber(r?.overdueAmount) ?? 0,
    daysValue: days ?? -1,
    unpaidCount: unpaid.length,
    lastReminderValue: r?.lastReminderAt ? Date.parse(r.lastReminderAt) || 0 : 0,
  };
}

function sumMoney(rows, field) {
  return rows.reduce((acc, r) => acc + (toNumber(r[field]) ?? 0), 0).toFixed(2);
}

/** GET /billing/debtors yanıtı → ekranın beklediği şekil (eksik alanlar güvenli varsayılanla). */
export function normalizeDebtors(raw) {
  const rows = (Array.isArray(raw?.rows) ? raw.rows : Array.isArray(raw) ? raw : []).map(normalizeRow);
  const t = raw?.totals ?? {};
  const due = toNumber(raw?.dueDay ?? raw?.paymentDueDay);
  return {
    asOf: raw?.asOf ?? null,
    dueDay: due && due > 0 ? due : null,
    totals: {
      students: toNumber(t.students) ?? rows.length,
      balance: t.balance ?? sumMoney(rows, "balance"),
      overdueAmount: t.overdueAmount ?? sumMoney(rows, "overdueAmount"),
    },
    rows,
  };
}

/** POST /reminders yanıtı → { sent: [id], skipped: [{studentId, reason}], recipientCount }. */
export function normalizeReminderResult(raw) {
  return {
    sent: Array.isArray(raw?.sent) ? raw.sent : [],
    skipped: Array.isArray(raw?.skipped) ? raw.skipped.map((s) => ({ studentId: s?.studentId ?? null, reason: s?.reason ?? null })) : [],
    recipientCount: toNumber(raw?.recipientCount) ?? 0,
  };
}

/**
 * Gönderim sonucu → toast metni. `nameOf(studentId)` verilirse tek öğrencide ad kullanılır.
 * @returns {{ severity: "success"|"info", summary: string, detail: string }}
 */
export function summarizeReminderResult(result, nameOf) {
  const r = normalizeReminderResult(result);
  const sentCount = r.sent.length;
  const counts = new Map();
  for (const s of r.skipped) counts.set(s.reason, (counts.get(s.reason) ?? 0) + 1);
  const skippedText = [...counts.entries()].map(([reason, n]) => `${n} ${skipReasonLabel(reason)}`).join(", ");

  const single = sentCount + r.skipped.length === 1;
  if (single && nameOf) {
    if (sentCount === 1) {
      return { severity: "success", summary: "Hatırlatma gönderildi", detail: `${nameOf(r.sent[0])} · ${r.recipientCount} veliye bildirim gitti.` };
    }
    return { severity: "info", summary: "Hatırlatma gönderilmedi", detail: `${nameOf(r.skipped[0].studentId)}: ${skipReasonLabel(r.skipped[0].reason)}.` };
  }

  const parts = [];
  if (sentCount > 0) parts.push(`${sentCount} öğrenci için ${r.recipientCount} veliye gönderildi.`);
  if (r.skipped.length > 0) parts.push(`${r.skipped.length} atlandı (${skippedText}).`);
  return {
    severity: sentCount > 0 ? "success" : "info",
    summary: sentCount > 0 ? "Hatırlatmalar gönderildi" : "Hatırlatma gönderilmedi",
    detail: parts.join(" ") || "Gönderilecek öğrenci yok.",
  };
}

/** Velilerin adları tek satır ("Ayşe Y., Mehmet Y." değil — tam ad, virgüllü). */
export function parentsText(parents) {
  if (!parents?.length) return "Veli yok";
  return parents.map((p) => p.fullName || "Adsız veli").join(", ");
}

/** "tel:" bağlantısı için yalnız rakam ve baştaki +. */
export function telHref(phone) {
  if (!phone) return null;
  const s = String(phone).trim();
  const digits = s.replace(/[^\d+]/g, "").replace(/(?!^)\+/g, "");
  return digits ? `tel:${digits}` : null;
}

/** Son hatırlatmadan bu yana geçen gün (Europe/Istanbul takvim günü): "bugün" / "dün" / "N gün önce". */
export function relativeDays(value, todayIso, toIsoDay) {
  if (!value || !todayIso || typeof toIsoDay !== "function") return null;
  const day = toIsoDay(value);
  if (!day) return null;
  const diff = Math.round((Date.parse(`${todayIso}T12:00:00Z`) - Date.parse(`${day}T12:00:00Z`)) / 86_400_000);
  if (Number.isNaN(diff)) return null;
  if (diff <= 0) return "bugün";
  if (diff === 1) return "dün";
  return `${diff} gün önce`;
}

/** Satırları `MAX_REMINDER_BATCH`lik parçalara böler (toplu gönderimde 400'ü önlemek için). */
export function chunkIds(ids, size = MAX_REMINDER_BATCH) {
  const out = [];
  for (let i = 0; i < ids.length; i += size) out.push(ids.slice(i, i + size));
  return out;
}

/** Birden çok parça yanıtını birleştirir. */
export function mergeReminderResults(results) {
  return results.map(normalizeReminderResult).reduce(
    (acc, r) => ({ sent: [...acc.sent, ...r.sent], skipped: [...acc.skipped, ...r.skipped], recipientCount: acc.recipientCount + r.recipientCount }),
    { sent: [], skipped: [], recipientCount: 0 }
  );
}
