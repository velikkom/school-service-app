package com.okulservisi.backend.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.payment.entity.PaymentStatus;
import com.okulservisi.backend.school.entity.School;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * docs/API.md §32 {@code GET /api/billing/debtors} (JSON + CSV), {@code POST /api/billing/debtors/reminders},
 * RBAC (docs/RBAC_MATRIX.md: yalnız ADMIN), §17 ayar doğrulaması ve §13 ekstrenin yeni alanları. Borçlu listesi
 * tüm öğrencileri kapsar; kesin doğrulama için her test kendi okulunu oluşturup {@code schoolId} ile süzer.
 * "Bugün" ayarlanabilir test saatinden gelir (2081+).
 */
class DebtorApiTest extends AbstractDebtIntegrationTest {

    private static final String DEBTORS = "/api/billing/debtors";
    private static final String REMINDERS = "/api/billing/debtors/reminders";

    @Autowired private ObjectMapper objectMapper;

    // ------------------------------------------------------------------ yardımcılar

    private JsonNode getJson(User user, String url) {
        ResponseEntity<String> response = restTemplate().exchange(url, HttpMethod.GET, new HttpEntity<>(auth(user)),
                String.class);
        assertThat(response.getStatusCode()).as(url + " → " + response.getBody()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    private HttpStatus status(User user, HttpMethod method, String url, Object body) {
        HttpHeaders headers = user == null ? new HttpHeaders() : auth(user);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return HttpStatus.valueOf(restTemplate().exchange(url, method, new HttpEntity<>(body, headers), String.class)
                .getStatusCode().value());
    }

    private JsonNode remind(User admin, List<Long> ids) {
        ResponseEntity<String> response = restTemplate().exchange(REMINDERS, HttpMethod.POST,
                new HttpEntity<>(Map.of("studentIds", ids), auth(admin)), String.class);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    private static List<Long> ids(JsonNode array, String field) {
        List<Long> out = new ArrayList<>();
        array.forEach(n -> out.add(field == null ? n.asLong() : n.get(field).asLong()));
        return out;
    }

    private static Map<Long, String> skipped(JsonNode body) {
        Map<Long, String> out = new HashMap<>();
        body.get("skipped").forEach(n -> out.put(n.get("studentId").asLong(), n.get("reason").asString()));
        return out;
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asString()));
        return out;
    }

    /** 2081-03-20, gün 10 → bir okul ve sıralama/tutar/gecikme senaryosu. */
    private record ListScenario(School school, Student cagla, Student deniz, Student cinar, Student derya,
            Student zeynep, Parent ismail) {
    }

    private ListScenario listScenario() {
        setToday(LocalDate.of(2081, 3, 20));
        paymentSettings(10, 3);
        School school = school("Borçlu Okulu");

        // 01/02/03 tahakkuk, 500 ödeme (FIFO) → Ocak kalan 500 → üç dönem gecikmiş: 2500, 10.01→20.03 = 69 gün.
        Student cagla = debtor("Çağla Işık", school);
        charge(cagla, "2081-01", "1000.00");
        charge(cagla, "2081-02", "1000.00");
        charge(cagla, "2081-03", "1000.00");
        payment(cagla, "500.00", PaymentStatus.COMPLETED);
        payment(cagla, "999.00", PaymentStatus.CANCELLED);
        Parent ismail = parent("İsmail Yıldız", "05321234567", true, cagla);
        parent("Pasif Hesaplı Veli", "05339876543", false, cagla);

        // 10 gün, gecikmiş 900 (aynı gün sayısı, daha büyük tutar önce).
        Student derya = debtor("Derya Ak", school);
        charge(derya, "2081-03", "900.00");
        // 10 gün, 800 — Türkçe ad sırası: Çınar < Deniz (Unicode sırasında Ç en sonda olurdu).
        Student deniz = debtor("Deniz Kaya", school);
        charge(deniz, "2081-03", "800.00");
        Student cinar = debtor("Çınar Er", school);
        charge(cinar, "2081-03", "800.00");
        // Henüz gecikmemiş: Nisan dönemi, son gün 10.04.
        Student zeynep = debtor("Zeynep Ün", school);
        charge(zeynep, "2081-04", "700.00");

        // Listeye girmeyenler: tamamen ödemiş ve fazla ödemiş.
        Student paid = debtor("Ödemiş Öğrenci", school);
        charge(paid, "2081-02", "1000.00");
        payment(paid, "1000.00", PaymentStatus.COMPLETED);
        Student over = debtor("Fazla Ödemiş", school);
        charge(over, "2081-02", "1000.00");
        payment(over, "1100.00", PaymentStatus.COMPLETED);
        return new ListScenario(school, cagla, deniz, cinar, derya, zeynep, ismail);
    }

    // ------------------------------------------------------------------ liste (JSON)

    @Test
    void list_rowsSortedAndExact_totalsOverFilteredRows() {
        ListScenario sc = listScenario();
        User admin = user(Role.ADMIN);

        JsonNode body = getJson(admin, DEBTORS + "?schoolId=" + sc.school().getId());

        assertThat(body.get("asOf").asString()).isEqualTo("2081-03-20");
        assertThat(body.get("dueDay").asInt()).isEqualTo(10);
        assertThat(ids(body.get("rows"), "studentId")).containsExactly(sc.cagla().getId(), sc.derya().getId(),
                sc.cinar().getId(), sc.deniz().getId(), sc.zeynep().getId());
        JsonNode totals = body.get("totals");
        assertThat(totals.get("students").asLong()).isEqualTo(5);
        assertThat(totals.get("balance").asString()).isEqualTo("5700.00");
        assertThat(totals.get("overdueAmount").asString()).isEqualTo("5000.00");

        JsonNode first = body.get("rows").get(0);
        assertThat(first.get("fullName").asString()).isEqualTo("Çağla Işık");
        assertThat(first.get("schoolName").asString()).isEqualTo(sc.school().getName());
        assertThat(first.get("balance").asString()).isEqualTo("2500.00");
        assertThat(first.get("overdueAmount").asString()).isEqualTo("2500.00");
        assertThat(strings(first.get("unpaidPeriods"))).containsExactly("2081-01", "2081-02", "2081-03");
        assertThat(first.get("oldestUnpaidPeriod").asString()).isEqualTo("2081-01");
        assertThat(first.get("dueDate").asString()).isEqualTo("2081-01-10");
        assertThat(first.get("daysOverdue").asInt()).isEqualTo(69);
        assertThat(first.get("lastReminderAt").isNull()).isTrue();
        // Pasif hesaplı veli de telefonla arama için listelenir (ada göre sıralı).
        // Sprint 13 B7: sıra Java'da Türkçe alfabeyle (DB harmanlamasından bağımsız) → kesin sıra doğrulanır.
        assertThat(first.get("parents")).hasSize(2);
        assertThat(first.get("parents").get(0).get("fullName").asString()).isEqualTo("İsmail Yıldız");
        assertThat(first.get("parents").get(1).get("fullName").asString()).isEqualTo("Pasif Hesaplı Veli");
        Map<String, JsonNode> parentsByName = new HashMap<>();
        first.get("parents").forEach(pn -> parentsByName.put(pn.get("fullName").asString(), pn));
        assertThat(parentsByName).containsOnlyKeys("İsmail Yıldız", "Pasif Hesaplı Veli");
        assertThat(parentsByName.get("İsmail Yıldız").get("phone").asString()).isEqualTo("05321234567");
        assertThat(parentsByName.get("İsmail Yıldız").get("parentId").asLong()).isEqualTo(sc.ismail().getId());

        JsonNode notYet = body.get("rows").get(4);
        assertThat(notYet.get("overdueAmount").asString()).isEqualTo("0.00");
        assertThat(notYet.get("daysOverdue").asInt()).isZero();
        assertThat(notYet.get("dueDate").asString()).as("en eski ödenmemiş dönemin son günü (henüz gecikmemiş)")
                .isEqualTo("2081-04-10");
        assertThat(notYet.get("parents")).isEmpty();
    }

    @Test
    void list_filters_minDaysOverdue_q_turkish_schoolId_validation() {
        ListScenario sc = listScenario();
        User admin = user(Role.ADMIN);
        String base = DEBTORS + "?schoolId=" + sc.school().getId();

        JsonNode min11 = getJson(admin, base + "&minDaysOverdue=11");
        assertThat(ids(min11.get("rows"), "studentId")).containsExactly(sc.cagla().getId());
        assertThat(min11.get("totals").get("students").asLong()).isEqualTo(1);
        assertThat(min11.get("totals").get("balance").asString()).isEqualTo("2500.00");
        assertThat(min11.get("totals").get("overdueAmount").asString()).isEqualTo("2500.00");

        assertThat(ids(getJson(admin, base + "&minDaysOverdue=10").get("rows"), "studentId")).hasSize(4);
        assertThat(ids(getJson(admin, base + "&minDaysOverdue=0").get("rows"), "studentId")).hasSize(5);

        // Türkçe büyük/küçük harf + ı/i: "IŞIK", "işık", "ÇAĞLA" aynı öğrenciyi bulur.
        for (String q : List.of("IŞIK", "işık", "ÇAĞLA", "çağla ışık")) {
            assertThat(ids(getJson(admin, base + "&q=" + q).get("rows"), "studentId")).as("q=" + q)
                    .containsExactly(sc.cagla().getId());
        }
        // Veli adında arama: "İsmail" → "ismail"/"ISMAIL" (İ/ı farkı gözetilmez).
        for (String q : List.of("ismail", "ISMAIL", "yildiz")) {
            JsonNode byParent = getJson(admin, base + "&q=" + q);
            assertThat(ids(byParent.get("rows"), "studentId")).as("q=" + q).containsExactly(sc.cagla().getId());
            assertThat(byParent.get("totals").get("balance").asString()).isEqualTo("2500.00");
        }
        // Öğrenci adında "er": Çınar Er; "Derya" da "er" içerir.
        assertThat(ids(getJson(admin, base + "&q=er").get("rows"), "studentId"))
                .containsExactlyInAnyOrder(sc.cinar().getId(), sc.derya().getId());
        JsonNode none = getJson(admin, base + "&q=bulunmayan-isim");
        assertThat(none.get("rows")).isEmpty();
        assertThat(none.get("totals").get("students").asLong()).isZero();
        assertThat(none.get("totals").get("balance").asString()).isEqualTo("0.00");

        // Bilinmeyen okul → boş liste; sayı olmayan değerler / negatif gün → 400; bilinmeyen format → 400.
        assertThat(getJson(admin, DEBTORS + "?schoolId=999999999").get("rows")).isEmpty();
        assertThat(status(admin, HttpMethod.GET, DEBTORS + "?schoolId=abc", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(admin, HttpMethod.GET, DEBTORS + "?minDaysOverdue=abc", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(admin, HttpMethod.GET, DEBTORS + "?minDaysOverdue=-1", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(admin, HttpMethod.GET, DEBTORS + "?format=xlsx", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(admin, HttpMethod.GET, base + "&format=json", null)).isEqualTo(HttpStatus.OK);
    }

    @Test
    void list_dueDayNull_nullsAndZeroOverdue_minDaysCountsNullAsZero() {
        ListScenario sc = listScenario();
        paymentSettings(null, 3);
        User admin = user(Role.ADMIN);
        String base = DEBTORS + "?schoolId=" + sc.school().getId();

        JsonNode body = getJson(admin, base);
        assertThat(body.get("dueDay").isNull()).isTrue();
        assertThat(body.get("rows")).hasSize(5);
        body.get("rows").forEach(row -> {
            assertThat(row.get("dueDate").isNull()).isTrue();
            assertThat(row.get("daysOverdue").isNull()).isTrue();
            assertThat(row.get("overdueAmount").asString()).isEqualTo("0.00");
        });
        assertThat(body.get("totals").get("overdueAmount").asString()).isEqualTo("0.00");
        assertThat(body.get("totals").get("balance").asString()).isEqualTo("5700.00");
        // Gecikme yokken sıra: tutar eşit (0) → Türkçe ad sırası.
        List<String> names = new ArrayList<>();
        body.get("rows").forEach(r -> names.add(r.get("fullName").asString()));
        assertThat(names).containsExactly("Çağla Işık", "Çınar Er", "Deniz Kaya", "Derya Ak", "Zeynep Ün");

        assertThat(getJson(admin, base + "&minDaysOverdue=1").get("rows")).isEmpty();
        assertThat(getJson(admin, base + "&minDaysOverdue=0").get("rows")).hasSize(5);
    }

    // ------------------------------------------------------------------ CSV

    @Test
    void csv_headerFilenameSpacedPhoneDecimalComma() {
        ListScenario sc = listScenario();
        User admin = user(Role.ADMIN);

        ResponseEntity<byte[]> response = restTemplate().exchange(
                DEBTORS + "?schoolId=" + sc.school().getId() + "&minDaysOverdue=11&format=CSV", HttpMethod.GET,
                new HttpEntity<>(auth(admin)), byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("text/csv");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .contains("attachment")
                .contains("filename=\"borclu-veliler-2081-03-20.csv\"")
                .contains("filename*=UTF-8''borclu-veliler-2081-03-20.csv");
        byte[] bytes = response.getBody();
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        String[] lines = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).split("\r\n");
        assertThat(lines[0]).isEqualTo("Öğrenci ID;Öğrenci;Okul;Veliler;Telefon;Bakiye;Geciken tutar;"
                + "Ödenmemiş dönemler;En eski dönem;Gecikme (gün);Son hatırlatma");
        assertThat(lines).hasSize(2);
        // Veli/telefon sırası Türkçe ad sırasıdır (Sprint 13 B7; DB harmanlamasından bağımsız).
        String names = "İsmail Yıldız, Pasif Hesaplı Veli";
        String phones = "0532 123 45 67, 0533 987 65 43";
        assertThat(lines[1]).isEqualTo(sc.cagla().getId() + ";Çağla Işık;" + sc.school().getName()
                + ";\"" + names + "\";\"" + phones + "\";2500,00;2500,00;"
                + "\"2081-01, 2081-02, 2081-03\";2081-01;69;");
    }

    // ------------------------------------------------------------------ elle hatırlatma

    @Test
    void manualReminder_sentSkippedReasonsOrderDuplicatesRecipientCount_textsAndLastReminderAt() {
        setToday(LocalDate.of(2082, 5, 14));
        paymentSettings(10, 3);
        User admin = user(Role.ADMIN);
        School school = school("Hatırlatma Okulu");

        Student a = debtor("Elif Kara", school);
        charge(a, "2082-04", "1000.00");
        Student b = debtor("Emre Kara", school);
        charge(b, "2082-05", "500.00");
        Parent shared = parent("Ortak Veli", null, true, a, b);
        Parent second = parent("İkinci Veli", null, true, a);

        Student paidNoParent = debtor("Borçsuz Velisiz", school); // NO_DEBT, NO_PARENT'tan önce gelir
        charge(paidNoParent, "2082-04", "300.00");
        payment(paidNoParent, "300.00", PaymentStatus.COMPLETED);
        Student noParent = debtor("Velisiz Borçlu", school);
        charge(noParent, "2082-04", "300.00");
        Student inactiveParentOnly = debtor("Pasif Velili", school);
        charge(inactiveParentOnly, "2082-04", "300.00");
        parent("Pasif Hesap", null, false, inactiveParentOnly);
        Student revokedOnly = debtor("Bağı Kalkmış", school);
        charge(revokedOnly, "2082-04", "300.00");
        link(parent("Eski Veli", null, true), revokedOnly, false);
        long missing = 987_654_321_012L;

        JsonNode body = remind(admin, List.of(a.getId(), missing, paidNoParent.getId(), noParent.getId(), a.getId(),
                inactiveParentOnly.getId(), revokedOnly.getId(), b.getId()));

        assertThat(ids(body.get("sent"), null)).containsExactly(a.getId(), b.getId());
        assertThat(ids(body.get("skipped"), "studentId")).as("istek sırası korunur, yinelenen id bir kez")
                .containsExactly(missing, paidNoParent.getId(), noParent.getId(), inactiveParentOnly.getId(),
                        revokedOnly.getId());
        assertThat(skipped(body)).containsEntry(missing, "NOT_FOUND")
                .containsEntry(paidNoParent.getId(), "NO_DEBT")
                .containsEntry(noParent.getId(), "NO_PARENT")
                .containsEntry(inactiveParentOnly.getId(), "NO_PARENT")
                .containsEntry(revokedOnly.getId(), "NO_PARENT");
        // 3 bildirim (a: 2 veli, b: 1 veli) ama farklı veli hesabı 2.
        assertThat(body.get("recipientCount").asInt()).isEqualTo(2);

        List<Map<String, Object>> rows = notificationsWithKey("pay-manual:" + a.getId() + ":2082-05-14");
        assertThat(rows).extracting(r -> r.get("recipient_user_id"))
                .containsExactlyInAnyOrder(shared.getUser().getId(), second.getUser().getId());
        assertThat(rows.get(0)).containsEntry("title", "Ödeme hatırlatması")
                .containsEntry("body", "Elif Kara için ödenmemiş servis ücretiniz bulunuyor. Ayrıntılar Ödemeler sayfasında.")
                .containsEntry("category", "REMINDER")
                .containsEntry("link", "/odemeler")
                .containsEntry("channel", "IN_APP");
        assertThat(notificationsWithKey("pay-manual:" + b.getId() + ":2082-05-14")).hasSize(1);

        // Aynı gün tekrar: ALREADY_SENT_TODAY, sent boş, recipientCount 0.
        JsonNode again = remind(admin, List.of(a.getId(), b.getId()));
        assertThat(again.get("sent")).isEmpty();
        assertThat(skipped(again)).containsEntry(a.getId(), "ALREADY_SENT_TODAY")
                .containsEntry(b.getId(), "ALREADY_SENT_TODAY");
        assertThat(again.get("recipientCount").asInt()).isZero();

        // Aynı gün eklenen yeni veli yalnız kendisi alır (diğerleri tekrar almaz).
        Parent newcomer = parent("Yeni Veli", null, true, a);
        JsonNode newcomerRun = remind(admin, List.of(a.getId()));
        assertThat(ids(newcomerRun.get("sent"), null)).containsExactly(a.getId());
        assertThat(newcomerRun.get("recipientCount").asInt()).isEqualTo(1);
        assertThat(notificationsWithKey("pay-manual:" + a.getId() + ":2082-05-14")).extracting(r -> r.get("recipient_user_id"))
                .contains(newcomer.getUser().getId()).hasSize(3);

        // Borçlu listesinde son hatırlatma zamanı görünür; hatırlatılmayan öğrencide null.
        JsonNode list = getJson(admin, DEBTORS + "?schoolId=" + school.getId());
        Map<Long, JsonNode> byId = new HashMap<>();
        list.get("rows").forEach(r -> byId.put(r.get("studentId").asLong(), r));
        assertThat(byId.get(a.getId()).get("lastReminderAt").isNull()).isFalse();
        assertThat(byId.get(a.getId()).get("lastReminderAt").asString()).isNotBlank();
        assertThat(byId.get(noParent.getId()).get("lastReminderAt").isNull()).isTrue();

        // Ertesi gün yeniden gönderilebilir (yeni anahtar).
        setToday(LocalDate.of(2082, 5, 15));
        JsonNode nextDay = remind(admin, List.of(a.getId()));
        assertThat(ids(nextDay.get("sent"), null)).containsExactly(a.getId());
        assertThat(nextDay.get("recipientCount").asInt()).isEqualTo(3);
        assertThat(notificationsWithKey("pay-manual:" + a.getId() + ":2082-05-15")).hasSize(3);
    }

    @Test
    void manualReminder_worksWithoutDueDay_whenBalancePositive() {
        setToday(LocalDate.of(2083, 2, 1));
        paymentSettings(null, 3);
        User admin = user(Role.ADMIN);
        Student s = debtor("Ayarsız Borçlu", school("Ayarsız Okulu"));
        charge(s, "2083-01", "100.00");
        parent("Ayarsız Veli", null, true, s);

        JsonNode body = remind(admin, List.of(s.getId()));
        assertThat(ids(body.get("sent"), null)).containsExactly(s.getId());
        assertThat(body.get("recipientCount").asInt()).isEqualTo(1);
    }

    @Test
    void manualReminder_requestValidation() {
        User admin = user(Role.ADMIN);
        assertThat(status(admin, HttpMethod.POST, REMINDERS, Map.of("studentIds", List.of())))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(admin, HttpMethod.POST, REMINDERS, Map.of())).isEqualTo(HttpStatus.BAD_REQUEST);
        List<Long> tooMany = LongStream.rangeClosed(1, 201).map(i -> 900_000_000_000L + i).boxed().toList();
        assertThat(status(admin, HttpMethod.POST, REMINDERS, Map.of("studentIds", tooMany)))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        List<Long> nullInside = new ArrayList<>();
        nullInside.add(null);
        Map<String, Object> withNull = new HashMap<>();
        withNull.put("studentIds", nullInside);
        assertThat(status(admin, HttpMethod.POST, REMINDERS, withNull)).isEqualTo(HttpStatus.BAD_REQUEST);

        // Tam 200 kabul edilir; hepsi bulunamadı → yine 200.
        List<Long> max = LongStream.rangeClosed(1, 200).map(i -> 900_000_000_000L + i).boxed().toList();
        JsonNode body = remind(admin, max);
        assertThat(body.get("sent")).isEmpty();
        assertThat(body.get("skipped")).hasSize(200);
        assertThat(skipped(body).values()).containsOnly("NOT_FOUND");
        assertThat(body.get("recipientCount").asInt()).isZero();
    }

    // ------------------------------------------------------------------ RBAC

    @Test
    void rbac_onlyAdmin_othersForbidden_anonymousUnauthorized_parentStillReadsOwnCharges() {
        for (Role role : List.of(Role.DRIVER, Role.HOSTESS, Role.PARENT, Role.STUDENT)) {
            User u = user(role);
            assertThat(status(u, HttpMethod.GET, DEBTORS, null)).as(role + " GET").isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(status(u, HttpMethod.GET, DEBTORS + "?format=csv", null)).as(role + " CSV")
                    .isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(status(u, HttpMethod.POST, REMINDERS, Map.of("studentIds", List.of(1L)))).as(role + " POST")
                    .isEqualTo(HttpStatus.FORBIDDEN);
        }
        assertThat(status(null, HttpMethod.GET, DEBTORS, null)).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status(null, HttpMethod.POST, REMINDERS, Map.of("studentIds", List.of(1L))))
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // /api/billing/charges PARENT'a (kendi çocukları) açık kalır.
        Student child = debtor("Kapsam Çocuk", school("Kapsam Okulu"));
        charge(child, "2084-01", "100.00");
        Parent p = parent("Kapsam Veli", null, true, child);
        JsonNode charges = getJson(p.getUser(), "/api/billing/charges?studentId=" + child.getId());
        assertThat(charges.get("content")).hasSize(1);
    }

    // ------------------------------------------------------------------ §17 ayarlar

    @Test
    void settings_paymentFields_patchValidationAndZeroClears() {
        User admin = user(Role.ADMIN);

        JsonNode set = patchSettings(admin, Map.of("paymentDueDay", 15, "reminderDaysBefore", 0));
        assertThat(set.get("paymentDueDay").asInt()).isEqualTo(15);
        assertThat(set.get("reminderDaysBefore").asInt()).isZero();
        JsonNode read = getJson(admin, "/api/settings");
        assertThat(read.get("paymentDueDay").asInt()).isEqualTo(15);
        assertThat(read.get("reminderDaysBefore").asInt()).isZero();

        // Gönderilmeyen alan değişmez.
        JsonNode other = patchSettings(admin, Map.of("reminderDaysBefore", 10));
        assertThat(other.get("paymentDueDay").asInt()).isEqualTo(15);
        assertThat(other.get("reminderDaysBefore").asInt()).isEqualTo(10);
        JsonNode bounds = patchSettings(admin, Map.of("paymentDueDay", 28, "reminderDaysBefore", 0));
        assertThat(bounds.get("paymentDueDay").asInt()).isEqualTo(28);
        assertThat(patchSettings(admin, Map.of("paymentDueDay", 1)).get("paymentDueDay").asInt()).isEqualTo(1);

        // 0 → kapatılır (null saklanır).
        JsonNode cleared = patchSettings(admin, Map.of("paymentDueDay", 0));
        assertThat(cleared.get("paymentDueDay").isNull()).isTrue();
        assertThat(institutionSettingsRepository.findFirstByOrderByIdAsc().orElseThrow().getPaymentDueDay()).isNull();

        for (Map<String, Object> bad : List.<Map<String, Object>>of(Map.of("paymentDueDay", 29),
                Map.of("paymentDueDay", -1), Map.of("reminderDaysBefore", 11), Map.of("reminderDaysBefore", -1))) {
            assertThat(status(admin, HttpMethod.PATCH, "/api/settings", bad)).as(bad.toString())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(status(user(Role.PARENT), HttpMethod.PATCH, "/api/settings", Map.of("paymentDueDay", 5)))
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    private JsonNode patchSettings(User admin, Map<String, Object> patch) {
        ResponseEntity<String> response = restTemplate().exchange("/api/settings", HttpMethod.PATCH,
                new HttpEntity<>(patch, auth(admin)), String.class);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    // ------------------------------------------------------------------ §13 ekstre

    @Test
    void statement_parentOwnChild_newOverdueFields_andNullDueDay() {
        setToday(LocalDate.of(2085, 3, 20));
        paymentSettings(10, 3);
        Student child = debtor("Ekstre Çocuk", school("Ekstre Okulu"));
        charge(child, "2085-02", "1000.00");
        charge(child, "2085-03", "1000.00");
        charge(child, "2085-04", "1000.00");
        payment(child, "400.00", PaymentStatus.COMPLETED);
        payment(child, "600.00", PaymentStatus.CANCELLED);
        Parent p = parent("Ekstre Veli", null, true, child);

        JsonNode st = getJson(p.getUser(), "/api/students/" + child.getId() + "/statement");
        assertThat(st.get("currentBalance").asString()).isEqualTo("2600.00");
        assertThat(st.get("paymentDueDay").asInt()).isEqualTo(10);
        // Şubat kalan 600 + Mart 1000 gecikmiş; Nisan değil. 10.02 → 20.03 (2085 artık değil) = 38 gün.
        assertThat(st.get("overdueAmount").asString()).isEqualTo("1600.00");
        assertThat(st.get("daysOverdue").asInt()).isEqualTo(38);

        paymentSettings(null, 3);
        JsonNode off = getJson(p.getUser(), "/api/students/" + child.getId() + "/statement");
        assertThat(off.get("paymentDueDay").isNull()).isTrue();
        assertThat(off.get("overdueAmount").asString()).isEqualTo("0.00");
        assertThat(off.get("daysOverdue").asInt()).isZero();

        // Başka velinin çocuğu → 404 (mevcut kapsam kuralı korunur).
        Parent stranger = parent("Yabancı Veli", null, true);
        assertThat(status(stranger.getUser(), HttpMethod.GET, "/api/students/" + child.getId() + "/statement", null))
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ Sprint 13 B7: veli sırası (Türkçe)

    @Test
    void list_parentsSortedTurkishAlphabetically_independentOfDbCollation_csvSameOrder() {
        setToday(LocalDate.of(2086, 3, 20));
        paymentSettings(10, 3);
        User admin = user(Role.ADMIN);
        School school = school("Veli Sırası Okulu");
        Student s = debtor("Sıralı Öğrenci", school);
        charge(s, "2086-02", "100.00");
        // Ekleme sırası ve Unicode sırası (C, S, Z, Ç, Ş) Türkçe sıradan (C, Ç, S, Ş, Z) farklıdır.
        Parent zeynep = parent("Zeynep Ak", "05320000005", true, s);
        Parent sule = parent("Şule Ak", "05320000004", true, s);
        Parent sedat = parent("Sedat Ak", "05320000003", true, s);
        Parent cagla = parent("Çağla Ak", "05320000002", true, s);
        Parent cem = parent("Cem Ak", "05320000001", false, s); // pasif hesap da listelenir

        JsonNode row = getJson(admin, DEBTORS + "?schoolId=" + school.getId()).get("rows").get(0);
        List<String> names = new ArrayList<>();
        row.get("parents").forEach(pn -> names.add(pn.get("fullName").asString()));
        assertThat(names).containsExactly("Cem Ak", "Çağla Ak", "Sedat Ak", "Şule Ak", "Zeynep Ak");
        assertThat(ids(row.get("parents"), "parentId")).containsExactly(cem.getId(), cagla.getId(), sedat.getId(),
                sule.getId(), zeynep.getId());

        ResponseEntity<byte[]> csv = restTemplate().exchange(DEBTORS + "?schoolId=" + school.getId() + "&format=csv",
                HttpMethod.GET, new HttpEntity<>(auth(admin)), byte[].class);
        assertThat(csv.getStatusCode()).isEqualTo(HttpStatus.OK);
        byte[] bytes = csv.getBody();
        String[] lines = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).split("\r\n");
        assertThat(lines[1]).contains("\"Cem Ak, Çağla Ak, Sedat Ak, Şule Ak, Zeynep Ak\"")
                .contains("\"0532 000 00 01, 0532 000 00 02, 0532 000 00 03, 0532 000 00 04, 0532 000 00 05\"");
    }

    @Test
    void list_parentsWithSameName_tieBrokenByParentId() {
        setToday(LocalDate.of(2086, 3, 20));
        paymentSettings(10, 3);
        User admin = user(Role.ADMIN);
        School school = school("Aynı Ad Okulu");
        Student s = debtor("Aynı Adlı Veliler Öğrencisi", school);
        charge(s, "2086-02", "100.00");
        Parent first = parent("Ayşe Can", null, true, s);
        Parent second = parent("Ayşe Can", null, true, s);
        Parent ali = parent("Ali Can", null, true, s);

        JsonNode row = getJson(admin, DEBTORS + "?schoolId=" + school.getId()).get("rows").get(0);
        long lo = Math.min(first.getId(), second.getId());
        long hi = Math.max(first.getId(), second.getId());
        assertThat(ids(row.get("parents"), "parentId")).containsExactly(ali.getId(), lo, hi);
    }

    // ------------------------------------------------------------------ Sprint 13 B4: toplu "bugün gönderildi mi"

    @Test
    void manualReminder_secondCallSameDay_allAlreadySentToday_batchOfManyStudents_noNewNotifications() {
        setToday(LocalDate.of(2087, 5, 14));
        paymentSettings(10, 3);
        User admin = user(Role.ADMIN);
        School school = school("Toplu Hatırlatma Okulu");
        List<Student> students = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Student st = debtor("Toplu Öğrenci " + i, school);
            charge(st, "2087-04", "100.00");
            students.add(st);
        }
        // Her öğrencinin kendi velisi; ilk ikisinin ortak velisi; bir öğrencide iki veli.
        Parent shared = parent("Toplu Ortak Veli", null, true, students.get(0), students.get(1));
        for (Student st : students) {
            parent("Toplu Veli " + st.getId(), null, true, st);
        }
        parent("Toplu İkinci Veli", null, true, students.get(5));
        List<Long> ids = students.stream().map(Student::getId).toList();
        String today = "2087-05-14";

        JsonNode first = remind(admin, ids);
        assertThat(ids(first.get("sent"), null)).containsExactlyElementsOf(ids);
        assertThat(first.get("skipped")).isEmpty();
        assertThat(first.get("recipientCount").asInt()).as("6 kendi velisi + ortak + ikinci").isEqualTo(8);
        Map<Long, Integer> countsAfterFirst = new HashMap<>();
        for (Student st : students) {
            countsAfterFirst.put(st.getId(), notificationsWithKey("pay-manual:" + st.getId() + ":" + today).size());
        }
        assertThat(countsAfterFirst.get(students.get(0).getId())).isEqualTo(2);
        assertThat(countsAfterFirst.get(students.get(2).getId())).isEqualTo(1);
        assertThat(countsAfterFirst.get(students.get(5).getId())).isEqualTo(2);

        JsonNode again = remind(admin, ids);
        assertThat(again.get("sent")).isEmpty();
        assertThat(ids(again.get("skipped"), "studentId")).containsExactlyElementsOf(ids);
        assertThat(skipped(again).values()).containsOnly("ALREADY_SENT_TODAY");
        assertThat(again.get("recipientCount").asInt()).isZero();
        for (Student st : students) {
            assertThat(notificationsWithKey("pay-manual:" + st.getId() + ":" + today)).as("tekrar bildirim yok")
                    .hasSize(countsAfterFirst.get(st.getId()));
        }
        assertThat(shared.getUser().getId()).isNotNull();
    }

    @Test
    void manualReminder_sameDay_mixedBatch_onlyNotYetRemindedStudentsSent_otherDayKeysDoNotBlock() {
        setToday(LocalDate.of(2087, 6, 14));
        paymentSettings(10, 3);
        User admin = user(Role.ADMIN);
        School school = school("Karışık Toplu Okulu");
        Student a = debtor("Karışık A", school);
        Student b = debtor("Karışık B", school);
        Student c = debtor("Karışık C", school);
        for (Student st : List.of(a, b, c)) {
            charge(st, "2087-05", "100.00");
        }
        Parent shared = parent("Karışık Ortak Veli", null, true, a, b);
        parent("Karışık C Veli", null, true, c);

        // Dün a'ya hatırlatma gitti: bugünkü kontrolü etkilemez.
        setToday(LocalDate.of(2087, 6, 13));
        assertThat(ids(remind(admin, List.of(a.getId())).get("sent"), null)).containsExactly(a.getId());
        setToday(LocalDate.of(2087, 6, 14));
        // Bugün yalnız a.
        assertThat(ids(remind(admin, List.of(a.getId())).get("sent"), null)).containsExactly(a.getId());

        // Toplu çağrı: a bugün aldı → ALREADY_SENT_TODAY; ortak veli b için ayrı anahtarla yine alır; c alır.
        JsonNode mixed = remind(admin, List.of(a.getId(), b.getId(), c.getId()));
        assertThat(ids(mixed.get("sent"), null)).containsExactly(b.getId(), c.getId());
        assertThat(skipped(mixed)).containsOnly(Map.entry(a.getId(), "ALREADY_SENT_TODAY"));
        assertThat(mixed.get("recipientCount").asInt()).isEqualTo(2);
        assertThat(notificationsWithKey("pay-manual:" + a.getId() + ":2087-06-14")).hasSize(1);
        assertThat(notificationsWithKey("pay-manual:" + b.getId() + ":2087-06-14")).extracting(r -> r.get("recipient_user_id"))
                .containsExactly(shared.getUser().getId());
    }
}
