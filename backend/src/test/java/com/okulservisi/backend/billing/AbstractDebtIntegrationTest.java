package com.okulservisi.backend.billing;

import com.okulservisi.backend.billing.entity.MonthlyCharge;
import com.okulservisi.backend.billing.repository.MonthlyChargeRepository;
import com.okulservisi.backend.contract.entity.Contract;
import com.okulservisi.backend.contract.entity.ContractStatus;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.parent.entity.ParentStudentLink;
import com.okulservisi.backend.payment.entity.Payment;
import com.okulservisi.backend.payment.entity.PaymentMethod;
import com.okulservisi.backend.payment.entity.PaymentStatus;
import com.okulservisi.backend.payment.repository.PaymentRepository;
import com.okulservisi.backend.school.entity.School;
import com.okulservisi.backend.school.repository.SchoolRepository;
import com.okulservisi.backend.settings.entity.InstitutionSettings;
import com.okulservisi.backend.settings.repository.InstitutionSettingsRepository;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * docs/API.md §32 entegrasyon testleri için ortak taban: ayarlanabilir {@link Clock} (borçlu listesi, elle
 * hatırlatma ve ekstre "bugün"ü enjekte edilen saatten okur), borç fixture'ları ve kurum ayarı satırının
 * (tek satırlık paylaşılan singleton) her testten sonra geri yüklenmesi.
 *
 * <p>İzolasyon: paylaşılan DB'de diğer test sınıflarının tahakkukları 2026 civarı dönemlerdedir. Bu sınıflar
 * 2071+ yıllarını kullanır ve her test kendi yılını/okulunu seçer; böylece zamanlayıcı sayımları ve borçlu
 * listesi (okul süzgeciyle) kesin değerlerle doğrulanır. Saat varsayılan olarak sistem saatidir; yalnız
 * {@link #setToday(LocalDate)} çağıran test sabitler, {@code @AfterEach} sıfırlar.
 */
@Import(DebtTestClockConfig.class)
public abstract class AbstractDebtIntegrationTest extends AbstractOperationsTest {

    protected static final ZoneId IST = ZoneId.of("Europe/Istanbul");

    /** Sabitlenebilir saat: {@code fixed} yoksa sistem UTC saati. {@code withZone} görünümü de sabitlemeyi izler. */
    public static class MutableClock extends Clock {
        private volatile Instant fixed;
        private final ZoneId zone;
        private final MutableClock root;

        public MutableClock() {
            this.zone = ZoneOffset.UTC;
            this.root = this;
        }

        private MutableClock(MutableClock root, ZoneId zone) {
            this.root = root;
            this.zone = zone;
        }

        public void set(Instant instant) {
            root.fixed = instant;
        }

        public void reset() {
            root.fixed = null;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {
            return new MutableClock(root, newZone);
        }

        @Override
        public Instant instant() {
            Instant f = root.fixed;
            return f != null ? f : Instant.now();
        }
    }

    @Autowired protected MutableClock clock;
    @Autowired protected MonthlyChargeRepository monthlyChargeRepository;
    @Autowired protected PaymentRepository paymentRepository;
    @Autowired protected SchoolRepository schoolRepository;
    @Autowired protected InstitutionSettingsRepository institutionSettingsRepository;
    @Autowired protected JdbcTemplate jdbcTemplate;

    private Short savedDueDay;
    private Short savedDaysBefore;
    private final Map<Long, Contract> contracts = new HashMap<>();
    private User paymentCreator;

    @BeforeEach
    void snapshotSettings() {
        InstitutionSettings s = institutionSettingsRepository.findFirstByOrderByIdAsc().orElseThrow();
        savedDueDay = s.getPaymentDueDay();
        savedDaysBefore = s.getReminderDaysBefore();
    }

    @AfterEach
    void restoreSettingsAndClock() {
        clock.reset();
        InstitutionSettings s = institutionSettingsRepository.findFirstByOrderByIdAsc().orElseThrow();
        s.setPaymentDueDay(savedDueDay);
        s.setReminderDaysBefore(savedDaysBefore);
        institutionSettingsRepository.save(s);
    }

    // ------------------------------------------------------------------ saat / ayar

    /** Europe/Istanbul günü öğlen. */
    protected void setToday(LocalDate day) {
        clock.set(day.atTime(LocalTime.NOON).atZone(IST).toInstant());
    }

    protected void paymentSettings(Integer dueDay, int daysBefore) {
        InstitutionSettings s = institutionSettingsRepository.findFirstByOrderByIdAsc().orElseThrow();
        s.setPaymentDueDay(dueDay == null ? null : dueDay.shortValue());
        s.setReminderDaysBefore((short) daysBefore);
        institutionSettingsRepository.save(s);
    }

    // ------------------------------------------------------------------ fixture'lar

    protected School school(String prefix) {
        School school = new School();
        school.setName(prefix + " " + UUID.randomUUID().toString().substring(0, 8));
        school.setActive(true);
        return schoolRepository.save(school);
    }

    /** Öğrenci (+ tahakkuklar için bir sözleşme). */
    protected Student debtor(String fullName, School school, boolean active) {
        Student student = new Student();
        student.setFullName(fullName);
        student.setBirthDate(LocalDate.of(2015, 6, 1));
        student.setActive(active);
        if (school != null) {
            student.setSchool(school);
            student.setSchoolName(school.getName());
        }
        student = studentRepository.save(student);
        Contract contract = new Contract();
        contract.setStudent(student);
        contract.setMonthlyFee(new BigDecimal("1000.00"));
        contract.setDiscountAmount(BigDecimal.ZERO);
        contract.setStartDate(LocalDate.of(2070, 1, 1));
        contract.setStatus(active ? ContractStatus.ACTIVE : ContractStatus.EXPIRED);
        contracts.put(student.getId(), contractRepository.save(contract));
        return student;
    }

    protected Student debtor(String fullName, School school) {
        return debtor(fullName, school, true);
    }

    protected void charge(Student student, String period, String amount) {
        MonthlyCharge charge = new MonthlyCharge();
        charge.setStudent(student);
        charge.setContract(contracts.get(student.getId()));
        charge.setPeriod(period);
        charge.setAmount(new BigDecimal(amount));
        monthlyChargeRepository.save(charge);
    }

    protected void payment(Student student, String amount, PaymentStatus status) {
        if (paymentCreator == null) {
            paymentCreator = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        }
        Payment payment = new Payment();
        payment.setStudent(student);
        payment.setAmount(new BigDecimal(amount));
        payment.setMethod(PaymentMethod.CASH);
        payment.setStatus(status);
        payment.setCreatedBy(paymentCreator);
        if (status == PaymentStatus.CANCELLED) {
            payment.setCancelledAt(Instant.now());
        }
        paymentRepository.save(payment);
    }

    /** Veli (hesabı {@code accountActive}) ve verilen öğrencilere aktif bağ. */
    protected Parent parent(String fullName, String phone, boolean accountActive, Student... students) {
        User parentUser = TestUsers.createUser(userRepository, passwordEncoder, Role.PARENT, accountActive);
        Parent parent = new Parent();
        parent.setUser(parentUser);
        parent.setFullName(fullName);
        parent.setPhone(phone);
        parent = parentRepository.save(parent);
        for (Student student : students) {
            link(parent, student, true);
        }
        return parent;
    }

    protected ParentStudentLink link(Parent parent, Student student, boolean active) {
        ParentStudentLink link = new ParentStudentLink();
        link.setParent(parent);
        link.setStudent(student);
        link.setRelationType("MOTHER");
        link.setActive(active);
        return parentStudentLinkRepository.save(link);
    }

    // ------------------------------------------------------------------ bildirimler

    /** Bir olay anahtarıyla yazılmış bildirimler (alıcı kimliğine göre sıralı). */
    protected List<Map<String, Object>> notificationsWithKey(String eventKey) {
        return jdbcTemplate.queryForList("SELECT recipient_user_id, channel, title, body, category, link "
                + "FROM notification WHERE event_key = ? ORDER BY recipient_user_id", eventKey);
    }

    /** Öğrenciye ait tüm ödeme hatırlatması bildirimleri sayısı (pay-due/pay-late/pay-manual). */
    protected long reminderCountForStudent(Student student) {
        Long count = jdbcTemplate.queryForObject("SELECT count(*) FROM notification WHERE event_key LIKE 'pay-due:"
                + student.getId() + ":%' OR event_key LIKE 'pay-late:" + student.getId()
                + ":%' OR event_key LIKE 'pay-manual:" + student.getId() + ":%'", Long.class);
        return count == null ? 0 : count;
    }
}
