"use client";

import { useAttendanceOutboxSync } from "@/features/trips/hooks/useAttendanceOutbox";

/**
 * DRIVER/HOSTESS için görünmez bileşen: telefondaki yoklama kuyruğunu (API §30) hangi sayfada olunursa olsun
 * arka planda gönderir. AppShell'de bir kez mount edilir.
 */
export default function AttendanceOutboxSync() {
  useAttendanceOutboxSync();
  return null;
}
