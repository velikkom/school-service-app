package com.okulservisi.backend.report.csv;

import com.okulservisi.backend.payment.entity.PaymentMethod;
import com.okulservisi.backend.report.dto.response.AttendanceReportResponse;
import com.okulservisi.backend.report.dto.response.CollectionsReportResponse;
import com.okulservisi.backend.report.dto.response.MonthlySummaryResponse;
import com.okulservisi.backend.report.dto.response.OccupancyReportResponse;
import com.okulservisi.backend.report.dto.response.PunctualityReportResponse;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.entity.TripStatus;
import org.springframework.stereotype.Component;

/**
 * docs/API.md §31 — rapor yanıtlarını ({@code format=csv}) CSV'ye çevirir. Başlıklar Türkçe; enum değerleri
 * arayüzdeki etiketlerle yazılır (yön: Toplama/Dağıtım, sefer durumu, ödeme yöntemi). Oranlar JSON'daki gibi 0–1 (4 basamak),
 * ortalamalar 1 basamak, tutarlar 2 basamak.
 */
@Component
public class ReportCsvExporter {

    /** §31 attendance CSV: öğrenci satırları. */
    public byte[] attendance(AttendanceReportResponse report) {
        CsvBuilder csv = new CsvBuilder().header("Öğrenci ID", "Ad Soyad", "Okul", "Güzergâhlar", "Sefer", "Bindi",
                "Gelmedi", "Kayıt yok", "Devamsızlık oranı");
        for (AttendanceReportResponse.Row row : report.rows()) {
            csv.number(row.studentId()).text(row.fullName()).text(row.schoolName())
                    .text(String.join(", ", row.routeNames())).number(row.trips()).number(row.boarded())
                    .number(row.absent()).number(row.noRecord()).decimal(row.absenceRate(), 4).endRow();
        }
        return csv.toBytes();
    }

    /** §31 punctuality CSV: sefer satırları ({@code trips}). */
    public byte[] punctuality(PunctualityReportResponse report) {
        CsvBuilder csv = new CsvBuilder().header("Sefer ID", "Tarih", "Güzergâh", "Yön", "Şoför", "Planlanan çıkış",
                "Başlama", "Gecikme (dk)", "Durum");
        for (PunctualityReportResponse.TripRow row : report.trips()) {
            csv.number(row.tripId()).text(row.businessDate()).text(row.routeName()).text(direction(row.direction()))
                    .text(row.driverName()).text(row.plannedStartTime()).text(row.startedTime())
                    .number(row.delayMinutes()).text(status(row.status())).endRow();
        }
        return csv.toBytes();
    }

    /** §31 occupancy CSV: güzergâh satırları. */
    public byte[] occupancy(OccupancyReportResponse report) {
        CsvBuilder csv = new CsvBuilder().header("Güzergâh ID", "Güzergâh", "Yön", "Atanan", "Kapasite",
                "Doluluk (%)", "Sefer", "Ortalama binen", "En çok binen");
        for (OccupancyReportResponse.RouteRow row : report.routes()) {
            csv.number(row.routeId()).text(row.routeName()).text(direction(row.direction())).number(row.assigned())
                    .number(row.capacity()).number(row.loadPercent()).number(row.trips()).decimal(row.avgBoarded(), 1)
                    .number(row.maxBoarded()).endRow();
        }
        return csv.toBytes();
    }

    /** §31 monthly-summary CSV: "Bölüm;Kalem;Değer" anahtar-değer satırları. */
    public byte[] monthlySummary(MonthlySummaryResponse report) {
        CsvBuilder csv = new CsvBuilder().header("Bölüm", "Kalem", "Değer");
        csv.text("Dönem").text("Ay").text(report.month()).endRow();
        MonthlySummaryResponse.Operations ops = report.operations();
        String o = "Operasyon";
        csv.text(o).text("Toplam sefer").number(ops.totalTrips()).endRow();
        csv.text(o).text("Tamamlanan").number(ops.completed()).endRow();
        csv.text(o).text("İptal").number(ops.cancelled()).endRow();
        csv.text(o).text("Zamanında").number(ops.onTime()).endRow();
        csv.text(o).text("Geç").number(ops.late()).endRow();
        csv.text(o).text("Ortalama gecikme (dk)").decimal(ops.avgDelayMinutes(), 1).endRow();
        csv.text(o).text("Bindi").number(ops.boarded()).endRow();
        csv.text(o).text("Gelmedi").number(ops.absent()).endRow();
        csv.text(o).text("Devam oranı").decimal(ops.attendanceRate(), 4).endRow();
        MonthlySummaryResponse.Finance fin = report.finance();
        String f = "Finans";
        csv.text(f).text("Tahakkuk").number(fin.charged()).endRow();
        csv.text(f).text("Tahsilat").number(fin.collected()).endRow();
        for (CollectionsReportResponse.MethodAmount m : fin.byMethod()) {
            csv.text(f).text("Tahsilat - " + method(m.method())).number(m.amount()).endRow();
        }
        csv.text(f).text("Toplam alacak").number(fin.receivableTotal()).endRow();
        for (AttendanceReportResponse.Row row : report.topAbsentees()) {
            csv.text("En çok devamsızlık").text(row.fullName()).number(row.absent()).endRow();
        }
        return csv.toBytes();
    }

    private static String direction(RouteDirection direction) {
        if (direction == null) {
            return null;
        }
        return switch (direction) {
            case MORNING -> "Toplama";
            case AFTERNOON -> "Dağıtım";
        };
    }

    private static String status(TripStatus status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case PLANNED -> "Planlandı";
            case IN_PROGRESS -> "Yolda";
            case COMPLETED -> "Tamamlandı";
            case CANCELLED -> "İptal edildi";
        };
    }

    private static String method(PaymentMethod method) {
        if (method == null) {
            return "";
        }
        return switch (method) {
            case CASH -> "Nakit";
            case BANK_TRANSFER -> "Havale/EFT";
            case CARD -> "Kart";
            case OTHER -> "Diğer";
        };
    }
}
