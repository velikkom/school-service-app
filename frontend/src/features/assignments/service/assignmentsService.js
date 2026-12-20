import { http } from "@/lib/http/client";
import { toQueryString as qs } from "@/lib/http/queryString";

/** Öğrenci–güzergâh/durak atamaları (API §8). */
export const assignmentsService = {
  list: (params) => http.get(`/assignments${qs(params)}`),
  get: (id) => http.get(`/assignments/${id}`),
  create: (body) => http.post("/assignments", body),
  update: (id, body) => http.patch(`/assignments/${id}`, body),
  /** 2026-12-14 atama panosu: tüm aktif öğrenciler + bu yön/tarihteki güzergâhları (düz dizi). */
  board: (params) => http.get(`/assignments/board${qs(params)}`),
  bulk: (body) => http.post("/assignments/bulk", body),
  bulkRemove: (body) => http.post("/assignments/bulk-remove", body),
  /** 2026-12-20 (V24, Sprint 7): atanmamış öğrenciler için güzergâh önerisi (yalnız okur). `{ direction, date }`. */
  suggestions: (params) => http.get(`/assignments/suggestions${qs(params)}`),
};
