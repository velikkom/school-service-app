/** Zil sayacı ve bildirim listeleri için ortak yenileme ayarı (Sprint 8: 30 sn, odakta yenile). */
export const NOTIFICATION_REFRESH_MS = 30_000;

export const notificationPolling = Object.freeze({
  refetchInterval: NOTIFICATION_REFRESH_MS,
  refetchOnWindowFocus: true,
});
