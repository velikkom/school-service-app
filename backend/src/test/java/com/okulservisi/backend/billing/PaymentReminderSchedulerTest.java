package com.okulservisi.backend.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.billing.debt.PaymentReminderScheduler;
import com.okulservisi.backend.billing.debt.PaymentReminderService.AutoRunResult;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.parent.entity.ParentStudentLink;
import com.okulservisi.backend.payment.entity.PaymentStatus;
import com.okulservisi.backend.student.entity.Student;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * docs/API.md §32 "Otomatik hatırlatmalar" — {@link PaymentReminderScheduler#run(LocalDate)} doğrudan çağrılır
 * (cron testlerde {@code app.notifications.scheduler.enabled=false} ile kapalı). Her test kendine ait bir yıl
 * (2071–2079) kullanır; diğer verilerin dönemleri pencere dışında kaldığından {@link AutoRunResult} sayımları kesindir.
 */
class PaymentReminderSchedulerTest extends AbstractDebtIntegrationTest {

    @Autowired private PaymentReminderScheduler scheduler;

    private static LocalDate day(String iso) {
        return LocalDate.parse(iso);
    }

    private static AutoRunResult result(int due, int late) {
        return new AutoRunResult(due, late);
    }

    @Test
    void upcomingWindow_lateNotice_noRepeat_exactTextsKeysCategoryLink() {
        paymentSettings(10, 3);
        Student s = debtor("Ali Yılmaz", school("Pencere Okulu"));
        charge(s, "2071-03", "1234.56");
        Parent p = parent("Ayşe Yılmaz", "05321234567", true, s);

        // Pencere: 10.03 − 3 = 07.03 … 10.03.
        assertThat(scheduler.run(day("2071-03-06"))).isEqualTo(result(0, 0));
        assertThat(scheduler.run(day("2071-03-07"))).isEqualTo(result(1, 0));
        assertThat(scheduler.run(day("2071-03-08"))).as("ikinci çalıştırma tekrar göndermez").isEqualTo(result(0, 0));
        assertThat(scheduler.run(day("2071-03-10"))).as("son gün gecikme değildir").isEqualTo(result(0, 0));
        assertThat(scheduler.run(day("2071-03-11"))).isEqualTo(result(0, 1));
        assertThat(scheduler.run(day("2071-03-12"))).isEqualTo(result(0, 0));

        List<Map<String, Object>> due = notificationsWithKey("pay-due:" + s.getId() + ":2071-03");
        assertThat(due).hasSize(1);
        assertThat(due.get(0)).containsEntry("recipient_user_id", p.getUser().getId())
                .containsEntry("channel", "IN_APP")
                .containsEntry("category", "REMINDER")
                .containsEntry("link", "/odemeler")
                .containsEntry("title", "Servis ücreti hatırlatması")
                .containsEntry("body", "Ali Yılmaz için Mart 2071 servis ücretinin son ödeme günü 10 Mart.");

        List<Map<String, Object>> late = notificationsWithKey("pay-late:" + s.getId() + ":2071-03");
        assertThat(late).hasSize(1);
        assertThat(late.get(0)).containsEntry("recipient_user_id", p.getUser().getId())
                .containsEntry("category", "REMINDER")
                .containsEntry("link", "/odemeler")
                .containsEntry("title", "Ödeme gecikti")
                .containsEntry("body", "Ali Yılmaz için Mart 2071 servis ücretinin son ödeme günü geçti. "
                        + "Ödeme yaptıysanız bu mesajı dikkate almayın.");

        // Tutar (telefon kilit ekranında görünür → push yükü de bu başlık/gövdedir) metne yazılmaz.
        for (Map<String, Object> row : List.of(due.get(0), late.get(0))) {
            String text = row.get("title") + " " + row.get("body");
            assertThat(text).doesNotContain("1234").doesNotContain("1.234").doesNotContain("TL").doesNotContain("₺");
        }
        assertThat(reminderCountForStudent(s)).isEqualTo(2);
    }

    @Test
    void reminderDaysBeforeZero_onlyDueDateItself() {
        paymentSettings(10, 0);
        Student s = debtor("Sıfır Gün", school("Sıfır Okulu"));
        charge(s, "2072-03", "500.00");
        parent("Sıfır Veli", null, true, s);

        assertThat(scheduler.run(day("2072-03-09"))).isEqualTo(result(0, 0));
        assertThat(scheduler.run(day("2072-03-10"))).isEqualTo(result(1, 0));
        assertThat(scheduler.run(day("2072-03-11"))).isEqualTo(result(0, 1));
        assertThat(notificationsWithKey("pay-due:" + s.getId() + ":2072-03").get(0).get("body"))
                .isEqualTo("Sıfır Gün için Mart 2072 servis ücretinin son ödeme günü 10 Mart.");
    }

    @Test
    void serverDownForDays_stillCatchesUpWithinUpcomingWindow() {
        paymentSettings(20, 5);
        Student s = debtor("Geç Çalışma", school("Geç Okulu"));
        charge(s, "2073-06", "500.00");
        parent("Geç Veli", null, true, s);

        // Pencere 15–20 Haziran; ilk çalıştırma 19'unda (sunucu kapalıydı) → yine de gider.
        assertThat(scheduler.run(day("2073-06-19"))).isEqualTo(result(1, 0));
        assertThat(notificationsWithKey("pay-due:" + s.getId() + ":2073-06").get(0).get("body"))
                .isEqualTo("Geç Çalışma için Haziran 2073 servis ücretinin son ödeme günü 20 Haziran.");
    }

    @Test
    void lateWindow_45Days_inclusive_46DaysNotSent() {
        paymentSettings(10, 3);
        Student old = debtor("Eski Borç", school("Eski Okulu"));
        charge(old, "2074-01", "500.00");
        parent("Eski Veli", null, true, old);
        Student recent = debtor("Yeni Borç", school("Yeni Okulu"));
        charge(recent, "2074-05", "500.00");
        parent("Yeni Veli", null, true, recent);

        // 10.01 + 46 gün = 25.02 → gecikti penceresi dışında (ayar ilk açıldığında eski borçlara yağmur yok).
        assertThat(scheduler.run(day("2074-02-25"))).isEqualTo(result(0, 0));
        assertThat(notificationsWithKey("pay-late:" + old.getId() + ":2074-01")).isEmpty();

        // 10.05 + 45 gün = 24.06 → hâlâ pencerede.
        assertThat(scheduler.run(day("2074-06-24"))).isEqualTo(result(0, 1));
        assertThat(notificationsWithKey("pay-late:" + recent.getId() + ":2074-05")).hasSize(1);
        assertThat(reminderCountForStudent(old)).isZero();
    }

    @Test
    void multipleUnpaidPeriods_fifo_lateForOldUpcomingForCurrent_paidPeriodSkipped() {
        paymentSettings(10, 3);
        Student s = debtor("Çok Dönem", school("Çok Okulu"));
        charge(s, "2075-01", "1000.00");
        charge(s, "2075-02", "1000.00");
        charge(s, "2075-03", "1000.00");
        // 1000 ödeme Ocak'ı kapatır (FIFO); iptal edilen ödeme sayılmaz.
        payment(s, "1000.00", PaymentStatus.COMPLETED);
        payment(s, "1000.00", PaymentStatus.CANCELLED);
        parent("Çok Veli", null, true, s);

        // 08.03: Şubat gecikmiş (10.02, 26 gün ≤ 45) → late; Mart penceresinde (07–10.03) → due; Ocak ödendi → yok.
        assertThat(scheduler.run(day("2075-03-08"))).isEqualTo(result(1, 1));
        assertThat(notificationsWithKey("pay-late:" + s.getId() + ":2075-02")).hasSize(1);
        assertThat(notificationsWithKey("pay-due:" + s.getId() + ":2075-03")).hasSize(1);
        assertThat(notificationsWithKey("pay-late:" + s.getId() + ":2075-01")).isEmpty();
        assertThat(notificationsWithKey("pay-due:" + s.getId() + ":2075-01")).isEmpty();
    }

    @Test
    void paidStudents_noReminders_partialPaymentStillReminds() {
        paymentSettings(10, 3);
        Student paid = debtor("Ödemiş Öğrenci", school("Ödeme Okulu"));
        charge(paid, "2076-03", "800.00");
        payment(paid, "800.00", PaymentStatus.COMPLETED);
        parent("Ödemiş Veli", null, true, paid);

        Student over = debtor("Fazla Ödemiş", school("Fazla Okulu"));
        charge(over, "2076-03", "800.00");
        payment(over, "900.00", PaymentStatus.COMPLETED);
        parent("Fazla Veli", null, true, over);

        Student partial = debtor("Kısmi Ödemiş", school("Kısmi Okulu"));
        charge(partial, "2076-03", "800.00");
        payment(partial, "799.99", PaymentStatus.COMPLETED);
        parent("Kısmi Veli", null, true, partial);

        assertThat(scheduler.run(day("2076-03-09"))).isEqualTo(result(1, 0));
        assertThat(reminderCountForStudent(paid)).isZero();
        assertThat(reminderCountForStudent(over)).isZero();
        assertThat(notificationsWithKey("pay-due:" + partial.getId() + ":2076-03")).hasSize(1);
    }

    @Test
    void dueDayNull_nothingSent_evenInsideAnyWindow() {
        paymentSettings(null, 3);
        Student s = debtor("Kapalı Ayar", school("Kapalı Okulu"));
        charge(s, "2077-03", "500.00");
        parent("Kapalı Veli", null, true, s);

        for (int d = 1; d <= 31; d++) {
            assertThat(scheduler.run(LocalDate.of(2077, 3, d))).isEqualTo(result(0, 0));
        }
        assertThat(reminderCountForStudent(s)).isZero();
    }

    @Test
    void recipients_onlyActiveLinksWithActiveAccounts_inactiveStudentStillReminded_noParentSkipped() {
        paymentSettings(10, 3);
        // Pasif (sözleşmesi bitmiş) öğrenci: borç sürer → hatırlatılır.
        Student s = debtor("Pasif Öğrenci", school("Alıcı Okulu"), false);
        charge(s, "2078-03", "500.00");
        Parent mother = parent("Anne Veli", "05321234567", true, s);
        Parent father = parent("Baba Veli", "05331234567", true, s);
        Parent inactiveAccount = parent("Pasif Hesap", "05341234567", false, s);
        Parent revoked = parent("Bağı Kaldırılmış", "05351234567", true);
        ParentStudentLink revokedLink = link(revoked, s, false);
        assertThat(revokedLink.isActive()).isFalse();

        Student orphan = debtor("Velisiz Öğrenci", school("Velisiz Okulu"));
        charge(orphan, "2078-03", "500.00");

        Student onlyInactive = debtor("Yalnız Pasif Veli", school("Pasif Veli Okulu"));
        charge(onlyInactive, "2078-03", "500.00");
        parent("Tek Pasif Hesap", null, false, onlyInactive);

        // 2 alıcı (anne + baba) → 2 yeni bildirim; diğer iki öğrenci atlanır.
        assertThat(scheduler.run(day("2078-03-08"))).isEqualTo(result(2, 0));
        List<Map<String, Object>> rows = notificationsWithKey("pay-due:" + s.getId() + ":2078-03");
        assertThat(rows).extracting(r -> r.get("recipient_user_id"))
                .containsExactlyInAnyOrder(mother.getUser().getId(), father.getUser().getId())
                .doesNotContain(inactiveAccount.getUser().getId(), revoked.getUser().getId());
        assertThat(reminderCountForStudent(orphan)).isZero();
        assertThat(reminderCountForStudent(onlyInactive)).isZero();

        // Sonradan eklenen veli aynı anahtarla bir kez alır; mevcut veliler tekrar almaz.
        Parent late = parent("Sonradan Veli", null, true, s);
        assertThat(scheduler.run(day("2078-03-09"))).isEqualTo(result(1, 0));
        assertThat(notificationsWithKey("pay-due:" + s.getId() + ":2078-03")).extracting(r -> r.get("recipient_user_id"))
                .contains(late.getUser().getId()).hasSize(3);
    }

    @Test
    void oneParentWithTwoIndebtedChildren_getsOneNotificationPerChild() {
        paymentSettings(10, 3);
        Student a = debtor("Kardeş Bir", school("Kardeş Okulu"));
        Student b = debtor("Kardeş İki", school("Kardeş Okulu"));
        charge(a, "2079-03", "500.00");
        charge(b, "2079-03", "600.00");
        Parent p = parent("Ortak Veli", null, true, a, b);

        assertThat(scheduler.run(day("2079-03-10"))).isEqualTo(result(2, 0));
        assertThat(notificationsWithKey("pay-due:" + a.getId() + ":2079-03").get(0))
                .containsEntry("recipient_user_id", p.getUser().getId())
                .containsEntry("body", "Kardeş Bir için Mart 2079 servis ücretinin son ödeme günü 10 Mart.");
        assertThat(notificationsWithKey("pay-due:" + b.getId() + ":2079-03").get(0))
                .containsEntry("body", "Kardeş İki için Mart 2079 servis ücretinin son ödeme günü 10 Mart.");
    }
}
