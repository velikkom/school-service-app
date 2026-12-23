package com.okulservisi.backend.report.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * docs/API.md §31 "Yönetici raporları" — küme tabanlı (set-based) yerel SQL sorguları. Sefer başına döngü YOK;
 * her rapor sabit sayıda sorguyla hesaplanır (bir aylık ~30 güzergâh verisi tek seferde).
 *
 * <p><b>Önemli:</b> {@code AttendanceEvent} entity'sindeki {@code @SQLRestriction("voided_at IS NULL")} yerel SQL'e
 * UYGULANMAZ; bu yüzden her yoklama sorgusu {@code voided_at IS NULL} süzgecini kendisi koyar. "Güncel durum"
 * {@code AttendanceStatusResolver} ile aynıdır: geçerli ve {@code is_correction = FALSE} satırlar (onaylanan düzeltme
 * talepleri yeni satırlarını {@code is_correction = FALSE} + {@code created_by_correction_id} ile yazar, yani
 * düzeltmeler dahildir). Öncelik: İNİŞ → bindi, DEVAMSIZLIK → gelmedi, BİNİŞ → bindi, hiçbiri → kayıt yok.
 *
 * <p>Ölçüm (yerel, 2026-12-22): ~1.400 sefer / 41.000 öğrenci-sefer içeren bir ay devam sorgusu &lt; 0,5 sn;
 * 366 günlük en geniş aralık (15.600 sefer / 470.000 yoklama) ≈ 1,6 sn.
 *
 * <p>Yolcu listesi (roster) kuralı {@code StudentRouteAssignmentRepository.isOnRoster} /
 * {@code findActiveByRouteAndDirectionAndBusinessDate} ile aynıdır: güzergâh + yön eşleşir ve
 * {@code valid_from <= business_date <= coalesce(valid_to, 9999-12-31)}.
 *
 * <p>Tür belirsizliğini önlemek için tarih/saat değerleri sayı olarak döndürülür (epoch günü / saniye).
 */
@Repository
@RequiredArgsConstructor
public class ReportQueryRepository {

    /** Gerçekleşen sefer tanımı (§31): başlamış ve durumu IN_PROGRESS/COMPLETED. */
    private static final String REALIZED_TRIP_CONDITION =
            "tr.started_at IS NOT NULL AND tr.status IN ('IN_PROGRESS', 'COMPLETED')";

    private final EntityManager entityManager;

    /** Devam raporu satırı (öğrenci bazında ham sayımlar). */
    public record AttendanceAggregate(Long studentId, String fullName, String schoolName, List<String> routeNames,
            long trips, long boarded, long absent, long noRecord) {
    }

    /** Dakiklik raporu için tek sefer satırı. */
    public record TripRow(Long tripId, LocalDate businessDate, Long routeId, String routeName, String direction,
            Long driverId, String driverName, Long plannedStartSecondOfDay, Long startedLocalEpochSecond,
            String status) {
    }

    /** Doluluk raporu güzergâh satırı. */
    public record RouteAssigned(Long routeId, String routeName, String direction, long assigned) {
    }

    /** Doluluk raporu biniş istatistiği. */
    public record RouteBoarding(long trips, BigDecimal avgBoarded, Integer maxBoarded) {
    }

    /** §31 attendance — gerçekleşen seferlerin yolcu listesindeki her öğrencinin sonucu, öğrenci bazında. */
    public List<AttendanceAggregate> attendance(LocalDate from, LocalDate to, Long schoolId, Long routeId) {
        StringBuilder sql = new StringBuilder()
                .append("WITH t AS (SELECT tr.id, tr.route_id, tr.direction, tr.business_date FROM trip tr ")
                .append("WHERE tr.business_date BETWEEN :from AND :to AND ").append(REALIZED_TRIP_CONDITION);
        if (routeId != null) {
            sql.append(" AND tr.route_id = :routeId");
        }
        // o: yolcu listesindeki her (sefer, öğrenci) için durum seviyesi; sr: önce (öğrenci, güzergâh) bazında
        // sayılır, böylece güzergâh adlarının DISTINCT birleştirmesi küçük bir küme üzerinde yapılır.
        sql.append("), ev AS (").append(eventLevelSql())
                .append("), o AS (SELECT a.student_id, t.route_id, COALESCE(ev.lvl, 0) AS lvl FROM t ")
                .append("JOIN student_route_assignment a ON a.route_id = t.route_id AND a.direction = t.direction ")
                .append("AND a.valid_from <= t.business_date ")
                .append("AND COALESCE(a.valid_to, DATE '9999-12-31') >= t.business_date ")
                .append("LEFT JOIN ev ON ev.trip_id = t.id AND ev.student_id = a.student_id")
                .append("), sr AS (SELECT o.student_id, o.route_id, count(*) AS trips, ")
                .append("count(*) FILTER (WHERE o.lvl IN (1, 3)) AS boarded, ")
                .append("count(*) FILTER (WHERE o.lvl = 2) AS absent, count(*) FILTER (WHERE o.lvl = 0) AS no_record ")
                .append("FROM o GROUP BY o.student_id, o.route_id) ")
                .append("SELECT s.id, s.full_name, COALESCE(sc.name, s.school_name), ")
                .append("string_agg(DISTINCT rt.name, chr(31) ORDER BY rt.name), ")
                .append("sum(sr.trips), sum(sr.boarded), sum(sr.absent), sum(sr.no_record) ")
                .append("FROM sr JOIN student s ON s.id = sr.student_id JOIN route rt ON rt.id = sr.route_id ")
                .append("LEFT JOIN school sc ON sc.id = s.school_id ");
        if (schoolId != null) {
            sql.append("WHERE s.school_id = :schoolId ");
        }
        sql.append("GROUP BY s.id, s.full_name, sc.name, s.school_name");

        Query query = entityManager.createNativeQuery(sql.toString());
        query.setParameter("from", from);
        query.setParameter("to", to);
        if (routeId != null) {
            query.setParameter("routeId", routeId);
        }
        if (schoolId != null) {
            query.setParameter("schoolId", schoolId);
        }
        List<AttendanceAggregate> result = new ArrayList<>();
        for (Object[] row : rows(query)) {
            String names = (String) row[3];
            List<String> routeNames = names == null ? List.of() : List.of(names.split("\u001f"));
            result.add(new AttendanceAggregate(toLong(row[0]), (String) row[1], (String) row[2], routeNames,
                    toLong(row[4]), toLong(row[5]), toLong(row[6]), toLong(row[7])));
        }
        return result;
    }

    /** §31 punctuality — aralıktaki TÜM seferler (iptal dahil), tarih + planlanan saate göre sıralı. */
    public List<TripRow> trips(LocalDate from, LocalDate to, Long routeId, Long driverId) {
        StringBuilder sql = new StringBuilder()
                .append("SELECT tr.id, tr.business_date - DATE '1970-01-01', tr.route_id, rt.name, tr.direction, ")
                .append("tr.driver_id, u.full_name, EXTRACT(EPOCH FROM tr.planned_start_time), ")
                .append("EXTRACT(EPOCH FROM (tr.started_at AT TIME ZONE 'Europe/Istanbul')), tr.status ")
                .append("FROM trip tr JOIN route rt ON rt.id = tr.route_id ")
                .append("JOIN driver d ON d.id = tr.driver_id JOIN app_user u ON u.id = d.user_id ")
                .append("WHERE tr.business_date BETWEEN :from AND :to");
        if (routeId != null) {
            sql.append(" AND tr.route_id = :routeId");
        }
        if (driverId != null) {
            sql.append(" AND tr.driver_id = :driverId");
        }
        sql.append(" ORDER BY tr.business_date, tr.planned_start_time NULLS LAST, rt.name, tr.id");

        Query query = entityManager.createNativeQuery(sql.toString());
        query.setParameter("from", from);
        query.setParameter("to", to);
        if (routeId != null) {
            query.setParameter("routeId", routeId);
        }
        if (driverId != null) {
            query.setParameter("driverId", driverId);
        }
        List<TripRow> result = new ArrayList<>();
        for (Object[] row : rows(query)) {
            result.add(new TripRow(toLong(row[0]), LocalDate.ofEpochDay(toLong(row[1])), toLong(row[2]),
                    (String) row[3], (String) row[4], toLong(row[5]), (String) row[6], toLongOrNull(row[7]),
                    toLongOrNull(row[8]), (String) row[9]));
        }
        return result;
    }

    /**
     * §31 occupancy — aktif güzergâhlar ve {@code onDate} tarihindeki aktif atama sayısı (güzergâhın yönünde).
     * Pasif öğrencilerin ({@code student.is_active = false}) atamaları sayılmaz (Sprint 13 B2).
     */
    public List<RouteAssigned> activeRoutesWithAssigned(LocalDate onDate, Long routeId) {
        StringBuilder sql = new StringBuilder()
                .append("SELECT rt.id, rt.name, rt.direction, (SELECT count(*) FROM student_route_assignment a ")
                .append("JOIN student s ON s.id = a.student_id AND s.is_active = TRUE ")
                .append("WHERE a.route_id = rt.id AND a.direction = rt.direction AND a.valid_from <= :onDate ")
                .append("AND COALESCE(a.valid_to, DATE '9999-12-31') >= :onDate) ")
                .append("FROM route rt WHERE rt.is_active = TRUE");
        if (routeId != null) {
            sql.append(" AND rt.id = :routeId");
        }
        Query query = entityManager.createNativeQuery(sql.toString());
        query.setParameter("onDate", onDate);
        if (routeId != null) {
            query.setParameter("routeId", routeId);
        }
        List<RouteAssigned> result = new ArrayList<>();
        for (Object[] row : rows(query)) {
            result.add(new RouteAssigned(toLong(row[0]), (String) row[1], (String) row[2], toLong(row[3])));
        }
        return result;
    }

    /**
     * §31 occupancy — her güzergâhın en son seferinin aracının kapasitesi. {@code from}/{@code to} verilirse yalnız
     * o aralıktaki seferler; ikisi de {@code null} ise güzergâhın tüm seferleri. "En son" = en geç tarih, sonra en
     * geç planlanan saat (boş olan en sonda), sonra en büyük id.
     */
    public Map<Long, Integer> latestTripCapacity(Collection<Long> routeIds, LocalDate from, LocalDate to) {
        if (routeIds.isEmpty()) {
            return Map.of();
        }
        StringBuilder sql = new StringBuilder()
                .append("SELECT DISTINCT ON (tr.route_id) tr.route_id, v.capacity FROM trip tr ")
                .append("JOIN vehicle v ON v.id = tr.vehicle_id WHERE tr.route_id IN (:routeIds)");
        if (from != null) {
            sql.append(" AND tr.business_date BETWEEN :from AND :to");
        }
        sql.append(" ORDER BY tr.route_id, tr.business_date DESC, tr.planned_start_time DESC NULLS LAST, tr.id DESC");
        Query query = entityManager.createNativeQuery(sql.toString());
        query.setParameter("routeIds", routeIds);
        if (from != null) {
            query.setParameter("from", from);
            query.setParameter("to", to);
        }
        Map<Long, Integer> result = new HashMap<>();
        for (Object[] row : rows(query)) {
            result.put(toLong(row[0]), (int) toLong(row[1]));
        }
        return result;
    }

    /**
     * §31 occupancy — güzergâh başına gerçekleşen sefer sayısı ve sefer başına binen öğrenci sayısının ortalaması /
     * en büyüğü. Binen = güncel durumu "bindi" olan öğrenci (yolcu listesiyle sınırlı DEĞİL — araçtaki fiili yük).
     */
    public Map<Long, RouteBoarding> boardingByRoute(LocalDate from, LocalDate to, Long routeId) {
        StringBuilder sql = new StringBuilder()
                .append("WITH t AS (SELECT tr.id, tr.route_id FROM trip tr ")
                .append("WHERE tr.business_date BETWEEN :from AND :to AND ").append(REALIZED_TRIP_CONDITION);
        if (routeId != null) {
            sql.append(" AND tr.route_id = :routeId");
        }
        sql.append("), ev AS (").append(eventLevelSql())
                .append("), b AS (SELECT t.id, t.route_id, count(ev.student_id) FILTER (WHERE ev.lvl IN (1, 3)) ")
                .append("AS boarded FROM t LEFT JOIN ev ON ev.trip_id = t.id GROUP BY t.id, t.route_id) ")
                .append("SELECT b.route_id, count(*), avg(b.boarded), max(b.boarded) FROM b GROUP BY b.route_id");
        Query query = entityManager.createNativeQuery(sql.toString());
        query.setParameter("from", from);
        query.setParameter("to", to);
        if (routeId != null) {
            query.setParameter("routeId", routeId);
        }
        Map<Long, RouteBoarding> result = new LinkedHashMap<>();
        for (Object[] row : rows(query)) {
            BigDecimal avg = row[2] == null ? null : new BigDecimal(row[2].toString());
            Integer max = row[3] == null ? null : (int) toLong(row[3]);
            result.put(toLong(row[0]), new RouteBoarding(toLong(row[1]), avg, max));
        }
        return result;
    }

    /** §31 monthly-summary — {@code monthly_charge.period} (YYYY-MM) için tahakkuk toplamı. */
    public BigDecimal sumChargesForPeriod(String period) {
        Object value = entityManager
                .createNativeQuery("SELECT COALESCE(sum(m.amount), 0) FROM monthly_charge m WHERE m.period = :period")
                .setParameter("period", period)
                .getSingleResult();
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }

    /**
     * "t" CTE'sindeki seferlerin geçerli yoklama kayıtlarından sefer+öğrenci başına durum seviyesi
     * ({@code AttendanceStatusResolver} önceliğiyle aynı): 3 = İNİŞ (bindi), 2 = DEVAMSIZLIK (gelmedi),
     * 1 = BİNİŞ (bindi); kayıt yoksa satır yok (çağıran 0 = kayıt yok sayar). Voided satırlar ve eski tip
     * {@code is_correction = TRUE} satırlar hariç.
     */
    private static String eventLevelSql() {
        return "SELECT ae.trip_id, ae.student_id, max(CASE ae.event_type WHEN 'DROPOFF' THEN 3 "
                + "WHEN 'ABSENCE' THEN 2 WHEN 'BOARDING' THEN 1 ELSE 0 END) AS lvl "
                + "FROM attendance_event ae WHERE ae.trip_id IN (SELECT id FROM t) "
                + "AND ae.voided_at IS NULL AND ae.is_correction = FALSE GROUP BY ae.trip_id, ae.student_id";
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query query) {
        return (List<Object[]>) query.getResultList();
    }

    private static long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString());
    }

    private static Long toLongOrNull(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.setScale(0, java.math.RoundingMode.FLOOR).longValueExact();
        }
        if (value instanceof Number number) {
            return (long) Math.floor(number.doubleValue());
        }
        return new BigDecimal(value.toString()).setScale(0, java.math.RoundingMode.FLOOR).longValueExact();
    }
}
