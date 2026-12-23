package com.okulservisi.backend.billing.debt;

import com.okulservisi.backend.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * docs/API.md §32 — borç hesabı için küme tabanlı (set-based) sorgular. Öğrenci başına sorgu YOK: her çağrı sabit
 * sayıda sorgu çalıştırır. {@code studentIds} {@code null} ise kapsam "tahakkuku olan tüm öğrenciler"dir (borçlu
 * listesi ve zamanlayıcı); doluysa yalnız o öğrenciler (elle hatırlatma, ekstre).
 */
@Repository
@RequiredArgsConstructor
public class DebtQueryRepository {

    /** Ödeme hatırlatması olay anahtarı önekleri (§32); V28 kısmi indeksiyle aynı koşul. */
    public static final String REMINDER_KEY_CONDITION =
            "(n.event_key LIKE 'pay-due:%' OR n.event_key LIKE 'pay-late:%' OR n.event_key LIKE 'pay-manual:%')";

    private final EntityManager entityManager;

    /** Öğrenci kimlik bilgisi (borçlu listesi satırı). */
    public record StudentInfo(Long studentId, String fullName, String schoolName, Long schoolId) {
    }

    /** Aktif veli bağı; {@code user} velinin hesabı (aktif olmayabilir — bildirim yalnız aktif hesaba gider). */
    public record ParentLink(Long studentId, Long parentId, String fullName, String phone, User user) {
    }

    /** öğrenci → (dönem → tahakkuk toplamı), dönemler artan sırada. */
    public Map<Long, Map<String, BigDecimal>> chargesByStudent(Collection<Long> studentIds) {
        StringBuilder sql = new StringBuilder(
                "SELECT mc.student_id, mc.period, SUM(mc.amount) FROM monthly_charge mc ");
        if (studentIds != null) {
            sql.append("WHERE mc.student_id IN (:ids) ");
        }
        sql.append("GROUP BY mc.student_id, mc.period ORDER BY mc.student_id, mc.period");
        Query query = entityManager.createNativeQuery(sql.toString());
        bindIds(query, studentIds);
        Map<Long, Map<String, BigDecimal>> result = new LinkedHashMap<>();
        for (Object row : query.getResultList()) {
            Object[] cols = (Object[]) row;
            result.computeIfAbsent(toLong(cols[0]), id -> new TreeMap<>())
                    .put((String) cols[1], toDecimal(cols[2]));
        }
        return result;
    }

    /** öğrenci → {@code COMPLETED} ödeme toplamı. */
    public Map<Long, BigDecimal> completedPaymentsByStudent(Collection<Long> studentIds) {
        StringBuilder sql = new StringBuilder(
                "SELECT p.student_id, SUM(p.amount) FROM payment p WHERE p.status = 'COMPLETED' ");
        if (studentIds != null) {
            sql.append("AND p.student_id IN (:ids) ");
        }
        sql.append("GROUP BY p.student_id");
        Query query = entityManager.createNativeQuery(sql.toString());
        bindIds(query, studentIds);
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Object row : query.getResultList()) {
            Object[] cols = (Object[]) row;
            result.put(toLong(cols[0]), toDecimal(cols[1]));
        }
        return result;
    }

    /** Öğrenci adı ve okulu (okul kaydı varsa adı, yoksa serbest metin {@code school_name} — §31 ile aynı). */
    public Map<Long, StudentInfo> studentInfo(Collection<Long> studentIds) {
        StringBuilder sql = new StringBuilder("SELECT s.id, s.full_name, COALESCE(sc.name, s.school_name), s.school_id "
                + "FROM student s LEFT JOIN school sc ON sc.id = s.school_id ");
        if (studentIds != null) {
            sql.append("WHERE s.id IN (:ids)");
        } else {
            sql.append("WHERE EXISTS (SELECT 1 FROM monthly_charge mc WHERE mc.student_id = s.id)");
        }
        Query query = entityManager.createNativeQuery(sql.toString());
        bindIds(query, studentIds);
        Map<Long, StudentInfo> result = new HashMap<>();
        for (Object row : query.getResultList()) {
            Object[] cols = (Object[]) row;
            Long id = toLong(cols[0]);
            result.put(id, new StudentInfo(id, (String) cols[1], (String) cols[2],
                    cols[3] == null ? null : toLong(cols[3])));
        }
        return result;
    }

    /** öğrenci → aktif veli bağları (veli adına göre sıralı). Velinin hesabı aynı sorguda yüklenir. */
    public Map<Long, List<ParentLink>> activeParentLinks(Collection<Long> studentIds) {
        StringBuilder jpql = new StringBuilder("select l.student.id, p.id, p.fullName, p.phone, u "
                + "from ParentStudentLink l join l.parent p join p.user u where l.active = true ");
        if (studentIds != null) {
            jpql.append("and l.student.id in :ids ");
        } else {
            jpql.append("and exists (select 1 from MonthlyCharge mc where mc.student.id = l.student.id) ");
        }
        jpql.append("order by l.student.id, p.fullName, p.id");
        Query query = entityManager.createQuery(jpql.toString());
        bindIds(query, studentIds);
        Map<Long, List<ParentLink>> result = new HashMap<>();
        for (Object row : query.getResultList()) {
            Object[] cols = (Object[]) row;
            Long studentId = (Long) cols[0];
            result.computeIfAbsent(studentId, id -> new java.util.ArrayList<>())
                    .add(new ParentLink(studentId, (Long) cols[1], (String) cols[2], (String) cols[3], (User) cols[4]));
        }
        return result;
    }

    /**
     * öğrenci → velilere gönderilmiş son ödeme hatırlatmasının zamanı ({@code pay-due:}/{@code pay-late:}/
     * {@code pay-manual:} anahtarlı bildirimlerin en yenisi; anahtarın 2. parçası öğrenci kimliğidir).
     */
    public Map<Long, Instant> lastReminderAt(Collection<Long> studentIds) {
        StringBuilder sql = new StringBuilder("SELECT split_part(n.event_key, ':', 2), MAX(n.created_at) "
                + "FROM notification n WHERE " + REMINDER_KEY_CONDITION + " ");
        if (studentIds != null) {
            sql.append("AND split_part(n.event_key, ':', 2) IN (:keys) ");
        }
        sql.append("GROUP BY split_part(n.event_key, ':', 2)");
        Query query = entityManager.createNativeQuery(sql.toString());
        if (studentIds != null) {
            query.setParameter("keys", studentIds.isEmpty() ? List.of("-")
                    : studentIds.stream().map(String::valueOf).toList());
        }
        Map<Long, Instant> result = new HashMap<>();
        for (Object row : query.getResultList()) {
            Object[] cols = (Object[]) row;
            Long studentId;
            try {
                studentId = Long.valueOf((String) cols[0]);
            } catch (NumberFormatException ex) {
                continue;
            }
            Instant at = toInstant(cols[1]);
            if (at != null) {
                result.put(studentId, at);
            }
        }
        return result;
    }

    private static void bindIds(Query query, Collection<Long> studentIds) {
        if (studentIds != null) {
            query.setParameter("ids", studentIds.isEmpty() ? List.of(-1L) : studentIds);
        }
    }

    private static Long toLong(Object value) {
        return ((Number) value).longValue();
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
    }

    private static Instant toInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof java.time.ZonedDateTime zdt) {
            return zdt.toInstant();
        }
        throw new IllegalStateException("Beklenmeyen zaman türü: " + value.getClass());
    }
}
