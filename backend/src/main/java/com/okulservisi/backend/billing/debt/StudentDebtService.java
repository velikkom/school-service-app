package com.okulservisi.backend.billing.debt;

import com.okulservisi.backend.billing.debt.StudentDebtCalculator.StudentDebt;
import com.okulservisi.backend.settings.entity.InstitutionSettings;
import com.okulservisi.backend.settings.repository.InstitutionSettingsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §32 — borç durumunun tek giriş noktası: veriyi {@link DebtQueryRepository} ile küme tabanlı yükler,
 * kuralı {@link StudentDebtCalculator} ile uygular. Borçlu listesi, hatırlatmalar ve ekstre bunu kullanır.
 */
@Service
@RequiredArgsConstructor
public class StudentDebtService {

    public static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    private final DebtQueryRepository debtQueryRepository;
    private final InstitutionSettingsRepository institutionSettingsRepository;
    private final Clock clock;

    /** Ödeme ayarları anlık görüntüsü (ayar satırı yoksa: gün yok, 3 gün önce). */
    public record PaymentSettings(Integer dueDay, int reminderDaysBefore) {
    }

    /** Europe/Istanbul bugünü (enjekte edilen {@link Clock}). */
    public LocalDate today() {
        return LocalDate.now(clock.withZone(ZONE));
    }

    /** Ayar satırını oluşturmadan okur (salt okunur akışlar için). */
    @Transactional(readOnly = true)
    public PaymentSettings paymentSettings() {
        Optional<InstitutionSettings> settings = institutionSettingsRepository.findFirstByOrderByIdAsc();
        Integer dueDay = settings.map(InstitutionSettings::getPaymentDueDay).map(Short::intValue).orElse(null);
        int before = settings.map(InstitutionSettings::getReminderDaysBefore).map(Short::intValue)
                .orElse((int) InstitutionSettings.DEFAULT_REMINDER_DAYS_BEFORE);
        return new PaymentSettings(dueDay, before);
    }

    /**
     * @param studentIds {@code null} → tahakkuku olan tüm öğrenciler; aksi halde yalnız verilenler (tahakkuku
     *                   olmayan öğrenci bakiyesi 0 olarak döner).
     * @return öğrenci → borç durumu (öğrenci kimliği sırasıyla).
     */
    @Transactional(readOnly = true)
    public Map<Long, StudentDebt> compute(Collection<Long> studentIds, Integer dueDay, LocalDate today) {
        Map<Long, Map<String, BigDecimal>> charges = debtQueryRepository.chargesByStudent(studentIds);
        Map<Long, BigDecimal> payments = debtQueryRepository.completedPaymentsByStudent(studentIds);
        Collection<Long> scope = studentIds != null ? studentIds : charges.keySet();
        Map<Long, StudentDebt> result = new LinkedHashMap<>();
        for (Long studentId : scope) {
            result.put(studentId, StudentDebtCalculator.compute(studentId, charges.getOrDefault(studentId, Map.of()),
                    payments.get(studentId), dueDay, today));
        }
        return result;
    }

    /** Tek öğrenci (ekstre): güncel ayar ve bugün ile. */
    @Transactional(readOnly = true)
    public StudentDebt computeOne(Long studentId, Integer dueDay, LocalDate today) {
        return compute(List.of(studentId), dueDay, today).get(studentId);
    }
}
