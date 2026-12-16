package com.okulservisi.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.parent.dto.request.ParentUpdateRequest;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.payment.dto.request.PaymentCreateRequest;
import com.okulservisi.backend.payment.dto.response.PaymentResponse;
import com.okulservisi.backend.payment.entity.PaymentMethod;
import com.okulservisi.backend.payment.repository.PaymentRepository;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.student.dto.request.StudentCreateRequest;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.user.dto.request.UserRoleChangeRequest;
import com.okulservisi.backend.user.dto.request.UserUpdateRequest;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Güvenlik denetimi S-2 (Idempotency-Key yeniden kullanımı), D-8 (kritik işlemler denetim kaydı, hassas
 * veri olmadan), D-2 (PATCH/PUT doğrulaması, kısmi güncelleme korunur) ve D-7 (alanlar diskte şifreli,
 * T.C. no tekilliği ve araması kör indeksle).
 */
class IntegrityAndAuditTest extends AbstractOperationsTest {

    @Autowired private PaymentRepository paymentRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String uniqueTc() {
        return String.valueOf(20_000_000_000L + Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L));
    }

    private Student studentWithDebt(String amount) {
        Student student = student("Ödeme " + UUID.randomUUID().toString().substring(0, 6), null);
        activeContract(student);
        jdbcTemplate.update("insert into monthly_charge (student_id, contract_id, period, amount) "
                + "select ?, id, '2026-01', ? from contract where student_id = ? limit 1", student.getId(), new BigDecimal(amount), student.getId());
        return student;
    }

    private ResponseEntity<String> pay(User admin, String key, Long studentId, String amount) {
        HttpHeaders headers = auth(admin);
        headers.set("Idempotency-Key", key);
        return restTemplate().exchange("/api/payments", HttpMethod.POST,
                new HttpEntity<>(new PaymentCreateRequest(studentId, new BigDecimal(amount), PaymentMethod.CASH, null), headers),
                String.class);
    }

    private List<Map<String, Object>> audit(String action, Long entityId) {
        return jdbcTemplate.queryForList("select actor_user_id, detail from audit_log where action = ? and entity_id = ?", action, entityId);
    }

    @Test
    void idempotencyKeyReuseWithDifferentRequest_isRejectedAndLeaksNothing() {
        User admin = user(Role.ADMIN);
        Student a = studentWithDebt("1000.00");
        Student b = studentWithDebt("1000.00");
        String key = "idem-" + UUID.randomUUID();

        assertThat(pay(admin, key, a.getId(), "300.00").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pay(admin, key, a.getId(), "300.00").getStatusCode()).as("aynı istek güvenle tekrarlanır").isEqualTo(HttpStatus.OK);

        ResponseEntity<String> otherStudent = pay(admin, key, b.getId(), "300.00");
        ResponseEntity<String> otherAmount = pay(admin, key, a.getId(), "250.00");
        assertThat(otherStudent.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(otherStudent.getBody()).contains("IDEMPOTENCY_KEY_REUSED").doesNotContain("\"studentId\"");
        assertThat(otherAmount.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(paymentRepository.findByStudentIdOrderByCreatedAtAsc(a.getId())).hasSize(1);
        assertThat(paymentRepository.findByStudentIdOrderByCreatedAtAsc(b.getId())).isEmpty();
    }

    @Test
    void paymentCreateAndCancel_areAuditedWithActor() {
        User admin = user(Role.ADMIN);
        Student s = studentWithDebt("800.00");
        ResponseEntity<PaymentResponse> created = restTemplate().exchange("/api/payments", HttpMethod.POST,
                new HttpEntity<>(new PaymentCreateRequest(s.getId(), new BigDecimal("200.00"), PaymentMethod.CASH, "not"), auth(admin)),
                PaymentResponse.class);
        Long id = created.getBody().id();

        restTemplate().exchange("/api/payments/" + id + "/cancel", HttpMethod.POST, new HttpEntity<>(auth(admin)), String.class);

        assertThat(audit("PAYMENT_CREATED", id)).singleElement()
                .satisfies(row -> assertThat(((Number) row.get("actor_user_id")).longValue()).isEqualTo(admin.getId()));
        assertThat(audit("PAYMENT_CANCELLED", id)).singleElement()
                .satisfies(row -> assertThat(((Number) row.get("actor_user_id")).longValue()).isEqualTo(admin.getId()));
        assertThat(jdbcTemplate.queryForObject("select cancelled_by_user_id from payment where id = ?", Long.class, id))
                .isEqualTo(admin.getId());
    }

    @Test
    void roleAndActiveChanges_areAuditedWithoutPersonalData() {
        User admin = user(Role.ADMIN);
        User target = user(Role.HOSTESS);

        restTemplate().exchange("/api/users/" + target.getId() + "/role", HttpMethod.POST,
                new HttpEntity<>(new UserRoleChangeRequest(Role.PARENT, null), auth(admin)), String.class);
        restTemplate().exchange("/api/users/" + target.getId() + "/deactivate", HttpMethod.POST, new HttpEntity<>(auth(admin)), String.class);

        List<Map<String, Object>> role = audit("USER_ROLE_CHANGED", target.getId());
        assertThat(role).singleElement().satisfies(row -> {
            assertThat(((Number) row.get("actor_user_id")).longValue()).isEqualTo(admin.getId());
            assertThat(row.get("detail").toString()).contains("HOSTESS").contains("PARENT").doesNotContain(target.getEmail());
        });
        assertThat(audit("USER_ACTIVE_CHANGED", target.getId())).singleElement()
                .satisfies(row -> assertThat(row.get("detail").toString()).contains("false").doesNotContain("@"));
    }

    @Test
    void patchValidationRejectsBlankAndOversizeButKeepsPartialUpdates() {
        User admin = user(Role.ADMIN);
        User target = user(Role.PARENT);
        String nameBefore = userRepository.findById(target.getId()).orElseThrow().getFullName();

        ResponseEntity<ApiError> blank = restTemplate().exchange("/api/users/" + target.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new UserUpdateRequest("   ", null, null, null), auth(admin)), ApiError.class);
        ResponseEntity<ApiError> tooLong = restTemplate().exchange("/api/users/" + target.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new UserUpdateRequest(null, "9".repeat(40), null, null), auth(admin)), ApiError.class);
        assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(tooLong.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(userRepository.findById(target.getId()).orElseThrow().getFullName()).isEqualTo(nameBefore);

        ResponseEntity<String> partial = restTemplate().exchange("/api/users/" + target.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new UserUpdateRequest(null, "5550001122", null, null), auth(admin)), String.class);
        assertThat(partial.getStatusCode()).isEqualTo(HttpStatus.OK);
        User after = userRepository.findById(target.getId()).orElseThrow();
        assertThat(after.getPhone()).isEqualTo("05550001122");
        assertThat(after.getFullName()).as("gönderilmeyen alan değişmez").isEqualTo(nameBefore);

        Route route = route(RouteDirection.MORNING);
        assertThat(restTemplate().exchange("/api/routes/" + route.getId(), HttpMethod.PATCH,
                new HttpEntity<>(Map.of("name", ""), auth(admin)), String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void parentTcNoMustMatchFormatAndBeUnique_withoutLeakingValue() {
        User admin = user(Role.ADMIN);
        Parent first = parentOf();
        Parent second = parentOf();
        String tc = uniqueTc();
        assertThat(restTemplate().exchange("/api/parents/" + first.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new ParentUpdateRequest(null, null, tc), auth(admin)), String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        ResponseEntity<String> badFormat = restTemplate().exchange("/api/parents/" + second.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new ParentUpdateRequest(null, null, "12ab"), auth(admin)), String.class);
        ResponseEntity<String> duplicate = restTemplate().exchange("/api/parents/" + second.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new ParentUpdateRequest(null, null, tc), auth(admin)), String.class);

        assertThat(badFormat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(duplicate.getBody()).doesNotContain(tc);
        assertThat(parentRepository.findById(second.getId()).orElseThrow().getTcNo()).isNull();
    }

    @Test
    void sensitiveFieldsAreEncryptedAtRest_andReadableThroughApi() {
        User admin = user(Role.ADMIN);
        String tc = uniqueTc();
        ResponseEntity<String> created = restTemplate().exchange("/api/students", HttpMethod.POST,
                new HttpEntity<>(new StudentCreateRequest("Şifreli Öğrenci", java.time.LocalDate.of(2015, 2, 2), tc, null, null), auth(admin)),
                String.class);
        assertThat(created.getStatusCode().is2xxSuccessful()).isTrue();
        Long id = jdbcTemplate.queryForObject("select id from student where full_name = 'Şifreli Öğrenci' order by id desc limit 1", Long.class);
        jdbcTemplate.update("update student set health_note = null where id = ?", id);

        String raw = jdbcTemplate.queryForObject("select tc_no from student where id = ?", String.class, id);
        assertThat(raw).startsWith("enc:v1:").doesNotContain(tc);
        assertThat(jdbcTemplate.queryForObject("select tc_no_hash from student where id = ?", String.class, id)).hasSize(64);
        assertThat(restTemplate().exchange("/api/students/" + id, HttpMethod.GET, new HttpEntity<>(auth(admin)), String.class).getBody())
                .contains(tc);

        ResponseEntity<String> duplicate = restTemplate().exchange("/api/students", HttpMethod.POST,
                new HttpEntity<>(new StudentCreateRequest("Kopya", java.time.LocalDate.of(2015, 2, 2), tc, null, null), auth(admin)),
                String.class);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // Eski (V17 öncesi) düz metin satır da okunabilir.
        Student legacy = student("Eski Kayıt", null);
        jdbcTemplate.update("update student set tc_no = ?, health_note = 'düz not' where id = ?", uniqueTc(), legacy.getId());
        assertThat(studentRepository.findById(legacy.getId()).orElseThrow().getHealthNote()).isEqualTo("düz not");
    }
}
