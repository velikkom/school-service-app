package com.okulservisi.backend.report.service.impl;

import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.attendance.repository.AttendanceEventRepository;
import com.okulservisi.backend.billing.repository.MonthlyChargeRepository;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.payment.repository.PaymentRepository;
import com.okulservisi.backend.report.dto.response.AttendanceReportResponse;
import com.okulservisi.backend.report.dto.response.CollectionsReportResponse;
import com.okulservisi.backend.report.dto.response.DailySummaryResponse;
import com.okulservisi.backend.report.dto.response.MonthlySummaryResponse;
import com.okulservisi.backend.report.dto.response.OccupancyReportResponse;
import com.okulservisi.backend.report.dto.response.PunctualityReportResponse;
import com.okulservisi.backend.report.dto.response.ReceivablesReportResponse;
import com.okulservisi.backend.report.repository.ReportQueryRepository;
import com.okulservisi.backend.report.service.ReportService;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.repository.TripRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md "14. Dashboard / Rapor" (bkz. docs/RBAC_MATRIX.md: {@code /api/reports/**} SADECE
 * ADMIN). Entity/migration GEREKTİRMEZ — sadece Trip/AttendanceEvent/MonthlyCharge/Payment
 * repository'lerine eklenen (additive) agregasyon sorgularını okur (bkz. CLAUDE.md görev tanımı).
 */
@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private final TripRepository tripRepository;
    private final AttendanceEventRepository attendanceEventRepository;
    private final PaymentRepository paymentRepository;
    private final MonthlyChargeRepository monthlyChargeRepository;
    private final ReportQueryRepository reportQueryRepository;

    @Override
    public DailySummaryResponse dailySummary(LocalDate businessDate) {
        if (businessDate == null) {
            throw new BadRequestException("date parametresi zorunludur (örn. '2026-10-20').");
        }
        long total = tripRepository.countByBusinessDate(businessDate);
        long planned = tripRepository.countByBusinessDateAndStatus(businessDate, TripStatus.PLANNED);
        long inProgress = tripRepository.countByBusinessDateAndStatus(businessDate, TripStatus.IN_PROGRESS);
        long completed = tripRepository.countByBusinessDateAndStatus(businessDate, TripStatus.COMPLETED);
        long cancelled = tripRepository.countByBusinessDateAndStatus(businessDate, TripStatus.CANCELLED);

        long boarding = attendanceEventRepository.countByTripBusinessDateAndEventType(
                businessDate, AttendanceEventType.BOARDING);
        long dropoff = attendanceEventRepository.countByTripBusinessDateAndEventType(
                businessDate, AttendanceEventType.DROPOFF);
        long absence = attendanceEventRepository.countByTripBusinessDateAndEventType(
                businessDate, AttendanceEventType.ABSENCE);

        return new DailySummaryResponse(businessDate, total, planned, inProgress, completed, cancelled,
                boarding, dropoff, absence);
    }

    @Override
    public CollectionsReportResponse collections(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BadRequestException("from ve to parametreleri zorunludur (örn. '2026-10-01').");
        }
        if (from.isAfter(to)) {
            throw new BadRequestException("from, to tarihinden sonra olamaz.");
        }
        Instant fromInstant = from.atStartOfDay(ISTANBUL).toInstant();
        Instant toInstantExclusive = to.plusDays(1).atStartOfDay(ISTANBUL).toInstant();

        BigDecimal total = paymentRepository.sumCompletedAmountBetween(fromInstant, toInstantExclusive);
        List<CollectionsReportResponse.MethodAmount> byMethod = paymentRepository
                .totalsByMethodBetween(fromInstant, toInstantExclusive).stream()
                .map(row -> new CollectionsReportResponse.MethodAmount(row.getMethod(), row.getTotal()))
                .toList();

        return new CollectionsReportResponse(from, to, total, byMethod);
    }

    @Override
    public ReceivablesReportResponse receivables() {
        BigDecimal totalCharged = monthlyChargeRepository.sumAllAmounts();
        BigDecimal totalCollected = paymentRepository.sumAllCompletedAmounts();
        return new ReceivablesReportResponse(totalCharged, totalCollected, totalCharged.subtract(totalCollected));
    }

    // ------------------------------------------------------------------------------------------------------------
    // §31 Yönetici raporları
    // ------------------------------------------------------------------------------------------------------------

    /** §31: en uzun izin verilen aralık (gün, uçlar dahil). */
    static final int MAX_RANGE_DAYS = 366;
    /** §31: gecikme ≤ 5 dk → zamanında; > 5 dk → geç. */
    static final int ON_TIME_TOLERANCE_MINUTES = 5;
    /** §31: dakiklik raporundaki sefer listesinin üst sınırı. */
    static final int MAX_TRIP_ROWS = 2000;

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter MONTH_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM").withResolverStyle(ResolverStyle.STRICT);

    /**
     * §31 {@code GET /api/reports/attendance} — gerçekleşen seferlerin yolcu listesindeki (roster kuralı, §9) her
     * öğrenci için bindi/gelmedi/kayıt yok sayımı. Sıra: {@code absenceRate} azalan, {@code absent} azalan, ad.
     */
    @Override
    @Transactional(readOnly = true)
    public AttendanceReportResponse attendance(LocalDate from, LocalDate to, Long schoolId, Long routeId) {
        validateRange(from, to);
        return buildAttendance(from, to, schoolId, routeId);
    }

    /**
     * §31 {@code GET /api/reports/punctuality} — planlanan çıkışa göre başlama gecikmesi; özet, güzergâh ve şoför
     * kırılımı ve en çok {@value #MAX_TRIP_ROWS} sefer satırı.
     */
    @Override
    @Transactional(readOnly = true)
    public PunctualityReportResponse punctuality(LocalDate from, LocalDate to, Long routeId, Long driverId) {
        validateRange(from, to);
        return buildPunctuality(from, to, routeId, driverId).response();
    }

    /** Dakiklik hesabı + aylık özet için tamamlanan sefer sayısı (tek sorgu). */
    private record PunctualityResult(PunctualityReportResponse response, long completed) {
    }

    private PunctualityResult buildPunctuality(LocalDate from, LocalDate to, Long routeId, Long driverId) {
        List<ReportQueryRepository.TripRow> rows = reportQueryRepository.trips(from, to, routeId, driverId);

        Map<Long, Stats> byRoute = new LinkedHashMap<>();
        Map<Long, String> routeNames = new LinkedHashMap<>();
        Map<Long, Stats> byDriver = new LinkedHashMap<>();
        Map<Long, String> driverNames = new LinkedHashMap<>();
        List<PunctualityReportResponse.TripRow> tripRows = new ArrayList<>();

        for (ReportQueryRepository.TripRow row : rows) {
            TripStatus status = TripStatus.valueOf(row.status());
            LocalTime planned = row.plannedStartSecondOfDay() == null ? null
                    : LocalTime.ofSecondOfDay(row.plannedStartSecondOfDay());
            LocalDateTime started = row.startedLocalEpochSecond() == null ? null
                    : LocalDateTime.ofEpochSecond(row.startedLocalEpochSecond(), 0, ZoneOffset.UTC);
            Integer delay = (planned == null || started == null) ? null
                    : (int) Math.round(Duration.between(row.businessDate().atTime(planned), started).getSeconds()
                            / 60.0);
            boolean realized = started != null
                    && (status == TripStatus.IN_PROGRESS || status == TripStatus.COMPLETED);

            byRoute.computeIfAbsent(row.routeId(), id -> new Stats()).add(status, realized, delay);
            routeNames.putIfAbsent(row.routeId(), row.routeName());
            byDriver.computeIfAbsent(row.driverId(), id -> new Stats()).add(status, realized, delay);
            driverNames.putIfAbsent(row.driverId(), row.driverName());
            if (tripRows.size() < MAX_TRIP_ROWS) {
                tripRows.add(new PunctualityReportResponse.TripRow(row.tripId(), row.businessDate(), row.routeName(),
                        RouteDirection.valueOf(row.direction()), row.driverName(),
                        planned == null ? null : planned.format(HH_MM),
                        started == null ? null : started.toLocalTime().format(HH_MM), delay, status));
            }
        }

        // Sprint 13 B3: özet, tablodaki güzergâh satırlarının toplamıdır (ayrı sayaç tutulmaz) ve "başlamadı",
        // kalan olarak türetilir; böylece tutarsız veride de (ör. started_at'i olmayan IN_PROGRESS/COMPLETED sefer)
        // totalTrips = startedCount + cancelledCount + notStartedCount ve özet = Σ byRoute (= Σ byDriver) tutar.
        Stats total = new Stats();
        byRoute.values().forEach(total::merge);
        PunctualityReportResponse.Summary summary = new PunctualityReportResponse.Summary(total.trips, total.started,
                total.cancelled, total.trips - total.started - total.cancelled, total.onTime, total.late,
                total.avgDelay());
        List<PunctualityReportResponse.RouteStat> routeStats = byRoute.entrySet().stream()
                .map(e -> new PunctualityReportResponse.RouteStat(e.getKey(), routeNames.get(e.getKey()),
                        e.getValue().trips, e.getValue().started, e.getValue().cancelled, e.getValue().onTime,
                        e.getValue().late, e.getValue().avgDelay()))
                .sorted(Comparator.comparing(PunctualityReportResponse.RouteStat::routeName, NAME_ORDER))
                .toList();
        List<PunctualityReportResponse.DriverStat> driverStats = byDriver.entrySet().stream()
                .map(e -> new PunctualityReportResponse.DriverStat(e.getKey(), driverNames.get(e.getKey()),
                        e.getValue().trips, e.getValue().started, e.getValue().cancelled, e.getValue().onTime,
                        e.getValue().late, e.getValue().avgDelay()))
                .sorted(Comparator.comparing(PunctualityReportResponse.DriverStat::driverName, NAME_ORDER))
                .toList();
        return new PunctualityResult(new PunctualityReportResponse(from, to, summary, routeStats, driverStats,
                tripRows, rows.size() > MAX_TRIP_ROWS), total.completed);
    }

    /**
     * §31 {@code GET /api/reports/occupancy} — aktif güzergâh başına {@code to} tarihindeki atanmış öğrenci / araç
     * kapasitesi ve gerçekleşen seferlerdeki binen sayısı. {@code loadPercent} azalan (null en sonda).
     */
    @Override
    @Transactional(readOnly = true)
    public OccupancyReportResponse occupancy(LocalDate from, LocalDate to, Long routeId) {
        validateRange(from, to);
        List<ReportQueryRepository.RouteAssigned> routes = reportQueryRepository.activeRoutesWithAssigned(to, routeId);
        List<Long> routeIds = routes.stream().map(ReportQueryRepository.RouteAssigned::routeId).toList();
        Map<Long, Integer> capacities = new LinkedHashMap<>(
                reportQueryRepository.latestTripCapacity(routeIds, from, to));
        List<Long> missing = routeIds.stream().filter(id -> !capacities.containsKey(id)).toList();
        capacities.putAll(reportQueryRepository.latestTripCapacity(missing, null, null));
        Map<Long, ReportQueryRepository.RouteBoarding> boarding =
                reportQueryRepository.boardingByRoute(from, to, routeId);

        List<OccupancyReportResponse.RouteRow> result = new ArrayList<>();
        for (ReportQueryRepository.RouteAssigned route : routes) {
            Integer capacity = capacities.get(route.routeId());
            Integer loadPercent = capacity == null || capacity == 0 ? null
                    : BigDecimal.valueOf(route.assigned() * 100L)
                            .divide(BigDecimal.valueOf(capacity), 0, RoundingMode.HALF_UP).intValue();
            ReportQueryRepository.RouteBoarding stats = boarding.get(route.routeId());
            long trips = stats == null ? 0 : stats.trips();
            Double avg = stats == null || stats.avgBoarded() == null ? null
                    : stats.avgBoarded().setScale(1, RoundingMode.HALF_UP).doubleValue();
            Integer max = stats == null ? null : stats.maxBoarded();
            result.add(new OccupancyReportResponse.RouteRow(route.routeId(), route.routeName(),
                    RouteDirection.valueOf(route.direction()), route.assigned(), capacity, loadPercent, trips, avg,
                    max));
        }
        result.sort(Comparator
                .comparing(OccupancyReportResponse.RouteRow::loadPercent,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(OccupancyReportResponse.RouteRow::routeName, NAME_ORDER));
        return new OccupancyReportResponse(from, to, result);
    }

    /**
     * §31 {@code GET /api/reports/monthly-summary?month=YYYY-MM} — ayın operasyon (dakiklik + devam) ve finans
     * özeti, en çok devamsızlık yapan 5 öğrenci. {@code receivableTotal} rapor anındaki toplam alacaktır (§14).
     */
    @Override
    @Transactional(readOnly = true)
    public MonthlySummaryResponse monthlySummary(String month) {
        YearMonth yearMonth = parseMonth(month);
        LocalDate from = yearMonth.atDay(1);
        LocalDate to = yearMonth.atEndOfMonth();

        PunctualityResult punctuality = buildPunctuality(from, to, null, null);
        AttendanceReportResponse attendance = buildAttendance(from, to, null, null);
        long completed = punctuality.completed();
        PunctualityReportResponse.Summary ps = punctuality.response().summary();
        MonthlySummaryResponse.Operations operations = new MonthlySummaryResponse.Operations(ps.totalTrips(),
                completed, ps.cancelledCount(), ps.onTimeCount(), ps.lateCount(), ps.avgDelayMinutes(),
                attendance.totals().boarded(), attendance.totals().absent(), attendance.totals().attendanceRate());

        String period = yearMonth.format(MONTH_FORMAT);
        CollectionsReportResponse collections = collections(from, to);
        MonthlySummaryResponse.Finance finance = new MonthlySummaryResponse.Finance(
                money(reportQueryRepository.sumChargesForPeriod(period)),
                money(collections.totalCollected()),
                collections.byMethod().stream()
                        .map(m -> new CollectionsReportResponse.MethodAmount(m.method(), money(m.amount())))
                        .toList(),
                money(receivables().totalReceivable()));

        List<AttendanceReportResponse.Row> topAbsentees = attendance.rows().stream()
                .filter(row -> row.absent() > 0)
                .limit(5)
                .toList();
        return new MonthlySummaryResponse(period, operations, finance, topAbsentees);
    }

    private AttendanceReportResponse buildAttendance(LocalDate from, LocalDate to, Long schoolId, Long routeId) {
        List<AttendanceReportResponse.Row> rows = new ArrayList<>();
        long trips = 0;
        long boarded = 0;
        long absent = 0;
        long noRecord = 0;
        for (ReportQueryRepository.AttendanceAggregate a
                : reportQueryRepository.attendance(from, to, schoolId, routeId)) {
            if (a.trips() == 0) {
                continue;
            }
            rows.add(new AttendanceReportResponse.Row(a.studentId(), a.fullName(), a.schoolName(), a.routeNames(),
                    a.trips(), a.boarded(), a.absent(), a.noRecord(), ratio(a.absent(), a.trips())));
            trips += a.trips();
            boarded += a.boarded();
            absent += a.absent();
            noRecord += a.noRecord();
        }
        rows.sort(Comparator.comparing(AttendanceReportResponse.Row::absenceRate, Comparator.reverseOrder())
                .thenComparing(AttendanceReportResponse.Row::absent, Comparator.reverseOrder())
                .thenComparing(AttendanceReportResponse.Row::fullName, NAME_ORDER)
                .thenComparing(AttendanceReportResponse.Row::studentId));
        AttendanceReportResponse.Totals totals = new AttendanceReportResponse.Totals(rows.size(), trips, boarded,
                absent, noRecord, ratio(boarded, trips));
        return new AttendanceReportResponse(from, to, totals, rows);
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BadRequestException("from ve to parametreleri zorunludur (örn. '2026-12-01').");
        }
        if (from.isAfter(to)) {
            throw new BadRequestException("from, to tarihinden sonra olamaz.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new BadRequestException("Tarih aralığı en fazla " + MAX_RANGE_DAYS + " gün olabilir.");
        }
    }

    private static YearMonth parseMonth(String month) {
        if (month == null || month.isBlank()) {
            throw new BadRequestException("month parametresi zorunludur (örn. '2026-12').");
        }
        try {
            return YearMonth.parse(month.trim(), MONTH_FORMAT);
        } catch (DateTimeParseException e) {
            throw new BadRequestException("month 'YYYY-MM' biçiminde olmalıdır (örn. '2026-12').");
        }
    }

    /** 0–1 arası oran, 4 basamak; payda 0 ise 0. */
    private static Double ratio(long numerator, long denominator) {
        if (denominator == 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    /** Türkçe ad sıralaması (büyük/küçük harf duyarsız; null en sonda). */
    private static final Comparator<String> NAME_ORDER = Comparator.nullsLast(
            Comparator.comparing(Function.identity(), java.text.Collator.getInstance(java.util.Locale.forLanguageTag("tr-TR"))));

    /** Dakiklik sayaçları (özet, güzergâh, şoför için aynı kural). */
    private static final class Stats {
        long trips;
        long started;
        long cancelled;
        long completed;
        long onTime;
        long late;
        long delaySum;
        long delayCount;

        void add(TripStatus status, boolean realized, Integer delay) {
            trips++;
            if (status == TripStatus.CANCELLED) {
                cancelled++;
            } else if (status == TripStatus.COMPLETED) {
                completed++;
            }
            if (!realized) {
                return;
            }
            started++;
            if (delay == null) {
                return;
            }
            if (delay <= ON_TIME_TOLERANCE_MINUTES) {
                onTime++;
            } else {
                late++;
            }
            delaySum += delay;
            delayCount++;
        }

        void merge(Stats other) {
            trips += other.trips;
            started += other.started;
            cancelled += other.cancelled;
            completed += other.completed;
            onTime += other.onTime;
            late += other.late;
            delaySum += other.delaySum;
            delayCount += other.delayCount;
        }

        Double avgDelay() {
            if (delayCount == 0) {
                return null;
            }
            return BigDecimal.valueOf(delaySum).divide(BigDecimal.valueOf(delayCount), 1, RoundingMode.HALF_UP)
                    .doubleValue();
        }
    }
}
