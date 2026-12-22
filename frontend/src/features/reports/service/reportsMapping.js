// API §31 yanıt normalizasyonu — alan adları sözleşmeyle aynıdır; backend'de bir ad farklı çıkarsa yalnız burası
// uyarlanır. Eksik diziler [] ve eksik nesneler {} olur; ekran bileşenleri null kontrolüyle uğraşmaz.

const arr = (v) => (Array.isArray(v) ? v : []);
const obj = (v) => (v && typeof v === "object" && !Array.isArray(v) ? v : {});

function attendanceRow(r) {
  const row = obj(r);
  return {
    studentId: row.studentId,
    fullName: row.fullName ?? "",
    schoolName: row.schoolName ?? null,
    routeNames: arr(row.routeNames),
    trips: row.trips ?? 0,
    boarded: row.boarded ?? 0,
    absent: row.absent ?? 0,
    noRecord: row.noRecord ?? 0,
    absenceRate: row.absenceRate ?? 0,
  };
}

export function normalizeAttendance(data) {
  const d = obj(data);
  const t = obj(d.totals);
  return {
    from: d.from,
    to: d.to,
    totals: {
      students: t.students ?? 0,
      trips: t.trips ?? 0,
      boarded: t.boarded ?? 0,
      absent: t.absent ?? 0,
      noRecord: t.noRecord ?? 0,
      attendanceRate: t.attendanceRate ?? null,
    },
    rows: arr(d.rows).map(attendanceRow),
  };
}

function groupRow(r, idKey, nameKey) {
  const row = obj(r);
  return {
    [idKey]: row[idKey],
    [nameKey]: row[nameKey] ?? "",
    trips: row.trips ?? 0,
    started: row.started ?? 0,
    cancelled: row.cancelled ?? 0,
    onTime: row.onTime ?? 0,
    late: row.late ?? 0,
    avgDelayMinutes: row.avgDelayMinutes ?? null,
  };
}

export function normalizePunctuality(data) {
  const d = obj(data);
  const s = obj(d.summary);
  return {
    from: d.from,
    to: d.to,
    summary: {
      totalTrips: s.totalTrips ?? 0,
      startedCount: s.startedCount ?? 0,
      cancelledCount: s.cancelledCount ?? 0,
      notStartedCount: s.notStartedCount ?? 0,
      onTimeCount: s.onTimeCount ?? 0,
      lateCount: s.lateCount ?? 0,
      avgDelayMinutes: s.avgDelayMinutes ?? null,
    },
    byRoute: arr(d.byRoute).map((r) => groupRow(r, "routeId", "routeName")),
    byDriver: arr(d.byDriver).map((r) => groupRow(r, "driverId", "driverName")),
    trips: arr(d.trips).map((r) => {
      const row = obj(r);
      return {
        tripId: row.tripId,
        businessDate: row.businessDate ?? null,
        routeName: row.routeName ?? "",
        direction: row.direction ?? null,
        driverName: row.driverName ?? null,
        plannedStartTime: row.plannedStartTime ?? null,
        startedTime: row.startedTime ?? null,
        delayMinutes: row.delayMinutes ?? null,
        status: row.status ?? null,
      };
    }),
    truncated: d.truncated === true,
  };
}

export function normalizeOccupancy(data) {
  const d = obj(data);
  return {
    from: d.from,
    to: d.to,
    routes: arr(d.routes).map((r) => {
      const row = obj(r);
      return {
        routeId: row.routeId,
        routeName: row.routeName ?? "",
        direction: row.direction ?? null,
        assigned: row.assigned ?? 0,
        capacity: row.capacity ?? null,
        loadPercent: row.loadPercent ?? null,
        trips: row.trips ?? 0,
        avgBoarded: row.avgBoarded ?? null,
        maxBoarded: row.maxBoarded ?? null,
      };
    }),
  };
}

export function normalizeMonthlySummary(data) {
  const d = obj(data);
  const o = obj(d.operations);
  const f = obj(d.finance);
  return {
    month: d.month,
    operations: {
      totalTrips: o.totalTrips ?? 0,
      completed: o.completed ?? 0,
      cancelled: o.cancelled ?? 0,
      onTime: o.onTime ?? 0,
      late: o.late ?? 0,
      avgDelayMinutes: o.avgDelayMinutes ?? null,
      boarded: o.boarded ?? 0,
      absent: o.absent ?? 0,
      attendanceRate: o.attendanceRate ?? null,
    },
    finance: {
      charged: f.charged ?? "0.00",
      collected: f.collected ?? "0.00",
      byMethod: arr(f.byMethod).map((m) => ({ method: obj(m).method, amount: obj(m).amount ?? "0.00" })),
      receivableTotal: f.receivableTotal ?? "0.00",
    },
    topAbsentees: arr(d.topAbsentees).map(attendanceRow),
  };
}
