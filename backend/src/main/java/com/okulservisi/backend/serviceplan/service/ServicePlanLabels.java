package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.notification.service.NotificationLinks;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * §33 bildirim metinleri (Türkçe, kısa; adres ve tutar yok). Örn. "Buca 30 Ağustos Toplama: 6 Ocak'tan itibaren
 * şoför Emre Çelik.", "7, 8, 9 Ocak", "1 Ocak (Yılbaşı) servis yok.".
 */
public final class ServicePlanLabels {

    public static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    /** Yönetici servis planı ekranı (frontend route). */
    public static final String ADMIN_LINK = "/servis-plani";

    private static final String[] MONTHS = {"Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz",
            "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"};
    /** Ay adının ayrılma hâli eki ("Ocak'tan", "Nisan'dan", "Eylül'den"). */
    private static final String[] FROM_SUFFIX = {"'tan", "'tan", "'tan", "'dan", "'tan", "'dan", "'dan",
            "'tan", "'den", "'den", "'dan", "'tan"};

    private ServicePlanLabels() {
    }

    public static String direction(RouteDirection direction) {
        return direction == RouteDirection.MORNING ? "Toplama" : "Dağıtım";
    }

    /** Örn. "Buca 30 Ağustos Toplama". */
    public static String route(Route route) {
        return route.getName() + " " + direction(route.getDirection());
    }

    /** Örn. "6 Ocak". */
    public static String day(LocalDate date) {
        return date.getDayOfMonth() + " " + MONTHS[date.getMonthValue() - 1];
    }

    /** Örn. "6 Ocak'tan itibaren". */
    public static String fromDay(LocalDate date) {
        return day(date) + FROM_SUFFIX[date.getMonthValue() - 1] + " itibaren";
    }

    /** Örn. "30, 31 Aralık, 1, 2 Ocak" (sıralı, tekrarsız). */
    public static String days(Collection<LocalDate> dates) {
        Map<YearMonth, List<String>> byMonth = new LinkedHashMap<>();
        for (LocalDate date : new TreeSet<>(dates)) {
            byMonth.computeIfAbsent(YearMonth.from(date), m -> new ArrayList<>()).add(String.valueOf(date.getDayOfMonth()));
        }
        List<String> parts = new ArrayList<>();
        byMonth.forEach((month, list) -> parts.add(String.join(", ", list) + " " + MONTHS[month.getMonthValue() - 1]));
        return String.join(", ", parts);
    }

    /** Personel → {@code /seferler}, veli/öğrenci → {@code /servisim}, yönetici → {@code /servis-plani}. */
    public static String linkFor(User user) {
        Role role = user.getRole();
        return switch (role) {
            case PARENT, STUDENT -> NotificationLinks.MY_SERVICE;
            case ADMIN -> ADMIN_LINK;
            default -> NotificationLinks.TRIPS;
        };
    }

    public static Function<User, String> links() {
        return ServicePlanLabels::linkFor;
    }
}
