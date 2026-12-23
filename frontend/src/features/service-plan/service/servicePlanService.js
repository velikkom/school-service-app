import { http } from "@/lib/http/client";
import { toQueryString as qs } from "@/lib/http/queryString";

/** Servis planı, aylık takvim, tatil takvimi ve toplu sefer değişikliği (API §33). Tümü ADMIN. */
export const servicePlanService = {
  list: (params) => http.get(`/service-plans${qs(params)}`),
  get: (id) => http.get(`/service-plans/${id}`),
  create: (body) => http.post("/service-plans", body),
  update: (id, body) => http.patch(`/service-plans/${id}`, body),
  end: (id) => http.del(`/service-plans/${id}`),
  generate: () => http.post("/service-plans/generate"),
  /** Ufuk dışı (veya kaldırılmış) bir gün için seferi plandan hemen oluşturur → TripResponse. */
  createTrip: (planId, date) => http.post(`/service-plans/${planId}/trips`, { date }),
  calendar: (month) => http.get(`/service-plans/calendar${qs({ month })}`),

  holidays: (year) => http.get(`/service-holidays${qs({ year })}`),
  addHolidays: (body) => http.post("/service-holidays", body),
  deleteHoliday: (id) => http.del(`/service-holidays/${id}`),

  bulkUpdateTrips: (body) => http.post("/trips/bulk-update", body),
  bulkCancelTrips: (body) => http.post("/trips/bulk-cancel", body),
};
