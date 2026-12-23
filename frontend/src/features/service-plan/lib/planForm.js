/**
 * Plan ve toplu değişiklik formlarının istek gövdeleri (saf, birim testli). API §33.
 */
import { WORKDAYS, sameWeekdays, sortWeekdays } from "./weekdays";

export const NO_HOSTESS = "";

const hhmm = (v) => (v ? String(v).slice(0, 5) : "");
const num = (v) => (v === "" || v == null ? null : Number(v));

/** Yeni plan formunun varsayılanları (Pzt–Cum, bugünden). */
export function planDefaults(today) {
  return {
    routeId: "",
    vehicleId: "",
    driverId: "",
    hostessId: NO_HOSTESS,
    plannedStartTime: "",
    weekdays: [...WORKDAYS],
    validFrom: today,
    validTo: "",
  };
}

/** Düzenleme formu değerleri (ServicePlanResponse → form). */
export function planToForm(plan) {
  return {
    routeId: plan.routeId != null ? String(plan.routeId) : "",
    vehicleId: plan.vehicleId != null ? String(plan.vehicleId) : "",
    driverId: plan.driverId != null ? String(plan.driverId) : "",
    hostessId: plan.hostessId != null ? String(plan.hostessId) : NO_HOSTESS,
    plannedStartTime: hhmm(plan.plannedStartTime),
    weekdays: sortWeekdays(plan.weekdays),
    validFrom: plan.validFrom ?? "",
    validTo: plan.validTo ?? "",
  };
}

/** POST /api/service-plans gövdesi. */
export function buildPlanCreate(v) {
  const body = {
    routeId: num(v.routeId),
    vehicleId: num(v.vehicleId),
    driverId: num(v.driverId),
    weekdays: sortWeekdays(v.weekdays),
    validFrom: v.validFrom,
  };
  if (v.hostessId) body.hostessId = num(v.hostessId);
  if (v.plannedStartTime) body.plannedStartTime = hhmm(v.plannedStartTime);
  if (v.validTo) body.validTo = v.validTo;
  return body;
}

/**
 * PATCH /api/service-plans/{id} gövdesi: yalnız değişen alanlar (null = değişmez). Hostes kaldırma `removeHostess`,
 * bitiş tarihini kaldırma `clearValidTo`. `routeId` gönderilmez (değiştirilemez). Saat temizlenemez (sözleşmede
 * kaldırma bayrağı yok); boş bırakılırsa mevcut saat korunur.
 */
export function buildPlanPatch(plan, v) {
  const body = {};
  const vehicleId = num(v.vehicleId);
  if (vehicleId != null && vehicleId !== plan.vehicleId) body.vehicleId = vehicleId;
  const driverId = num(v.driverId);
  if (driverId != null && driverId !== plan.driverId) body.driverId = driverId;
  const hostessId = num(v.hostessId);
  if (hostessId != null && hostessId !== plan.hostessId) body.hostessId = hostessId;
  if (hostessId == null && plan.hostessId != null) body.removeHostess = true;
  const time = hhmm(v.plannedStartTime);
  if (time && time !== hhmm(plan.plannedStartTime)) body.plannedStartTime = time;
  if (!sameWeekdays(v.weekdays, plan.weekdays)) body.weekdays = sortWeekdays(v.weekdays);
  if (v.validFrom && v.validFrom !== plan.validFrom) body.validFrom = v.validFrom;
  if (v.validTo && v.validTo !== plan.validTo) body.validTo = v.validTo;
  if (!v.validTo && plan.validTo) body.clearValidTo = true;
  return body;
}

export const BULK_KEEP = "__keep__";
export const BULK_REMOVE_HOSTESS = "__remove__";

/**
 * POST /api/trips/bulk-update gövdesi. Boş alan = değişmez. Hostes: BULK_KEEP (değişmez), BULK_REMOVE_HOSTESS
 * (kaldır) veya hostes id. En az bir alan yoksa `null` döner.
 */
export function buildBulkUpdate(tripIds, v) {
  const body = { tripIds: [...tripIds] };
  if (v.vehicleId) body.vehicleId = num(v.vehicleId);
  if (v.driverId) body.driverId = num(v.driverId);
  if (v.hostessId === BULK_REMOVE_HOSTESS) body.removeHostess = true;
  else if (v.hostessId && v.hostessId !== BULK_KEEP) body.hostessId = num(v.hostessId);
  if (v.plannedStartTime) body.plannedStartTime = hhmm(v.plannedStartTime);
  return Object.keys(body).length > 1 ? body : null;
}

/** Plan tarih aralığı metni: "06.01.2027 – süresiz" gibi; biçimleyici dışarıdan verilir. */
export function planRangeText(plan, fmt) {
  const from = plan?.validFrom ? fmt(plan.validFrom) : "—";
  return plan?.validTo ? `${from} – ${fmt(plan.validTo)}` : `${from} – süresiz`;
}

/** Plan bugün geçerli mi / ileride mi / bitmiş mi? */
export function planPhase(plan, today) {
  if (plan?.validTo && plan.validTo < today) return "ended";
  if (plan?.validFrom && plan.validFrom > today) return "future";
  return "active";
}
