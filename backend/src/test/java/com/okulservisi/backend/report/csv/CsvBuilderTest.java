package com.okulservisi.backend.report.csv;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.payment.entity.PaymentMethod;
import com.okulservisi.backend.report.dto.response.AttendanceReportResponse;
import com.okulservisi.backend.report.dto.response.CollectionsReportResponse;
import com.okulservisi.backend.report.dto.response.MonthlySummaryResponse;
import com.okulservisi.backend.report.dto.response.OccupancyReportResponse;
import com.okulservisi.backend.report.dto.response.PunctualityReportResponse;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.entity.TripStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** docs/API.md §31 CSV biçimi — {@link CsvBuilder} ve {@link ReportCsvExporter} birim testleri (Spring/DB yok). */
class CsvBuilderTest {

    private static String body(byte[] bytes) {
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    }

    @Test
    void emptyBuilder_isOnlyBom() {
        assertThat(new CsvBuilder().toBytes()).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
    }

    @Test
    void rows_semicolonSeparated_crlfTerminated_openRowFlushedOnToBytes() {
        byte[] bytes = new CsvBuilder().header("A", "B").text("x").number(1).endRow().text("y").number(2).toBytes();
        assertThat(body(bytes)).isEqualTo("A;B\r\nx;1\r\ny;2\r\n");
    }

    @Test
    void nulls_becomeEmptyCells() {
        byte[] bytes = new CsvBuilder().text(null).number(null).decimal(null, 2).text("z").toBytes();
        assertThat(body(bytes)).isEqualTo(";;;z\r\n");
    }

    @Test
    void numbers_useDecimalComma_andNeverGetInjectionPrefix() {
        byte[] bytes = new CsvBuilder()
                .number(-3).number(new BigDecimal("2500.50")).number(1.5).number(12L)
                .decimal(0.33333, 4).decimal(1.0, 1).decimal(0.00005, 4).decimal(-2.25, 1)
                .toBytes();
        assertThat(body(bytes)).isEqualTo("-3;2500,50;1,5;12;0,3333;1,0;0,0001;-2,3\r\n");
    }

    @Test
    void bigDecimal_isPlainNotScientific() {
        assertThat(body(new CsvBuilder().number(new BigDecimal("1E+3")).toBytes())).isEqualTo("1000\r\n");
    }

    @Test
    void escapeText_formulaPrefixes() {
        assertThat(CsvBuilder.escapeText("=SUM(A1)")).isEqualTo("'=SUM(A1)");
        assertThat(CsvBuilder.escapeText("+90 555")).isEqualTo("'+90 555");
        assertThat(CsvBuilder.escapeText("-3")).isEqualTo("'-3");
        assertThat(CsvBuilder.escapeText("@cmd")).isEqualTo("'@cmd");
        assertThat(CsvBuilder.escapeText("\tTab")).isEqualTo("'\tTab");
        // CR ile başlayan: önek + CR içerdiği için tırnak.
        assertThat(CsvBuilder.escapeText("\rX")).isEqualTo("\"'\rX\"");
        // Ortada geçen işaretler önek almaz.
        assertThat(CsvBuilder.escapeText("Ali = Veli")).isEqualTo("Ali = Veli");
        assertThat(CsvBuilder.escapeText("a-b")).isEqualTo("a-b");
        assertThat(CsvBuilder.escapeText("")).isEqualTo("");
        assertThat(CsvBuilder.escapeText(" =x")).as("baştaki boşluk atlanır").isEqualTo("' =x");
        assertThat(CsvBuilder.escapeText("\u00A0+x")).isEqualTo("'\u00A0+x");
        assertThat(CsvBuilder.escapeText("\uFF1D1+1")).as("tam genişlikli =").isEqualTo("'\uFF1D1+1");
        assertThat(CsvBuilder.escapeText("\nX")).isEqualTo("\"'\nX\"");
        assertThat(CsvBuilder.escapeText("   ")).isEqualTo("   ");
    }

    @Test
    void escapeText_quoting() {
        assertThat(CsvBuilder.escapeText("a;b")).isEqualTo("\"a;b\"");
        assertThat(CsvBuilder.escapeText("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(CsvBuilder.escapeText("line1\nline2")).isEqualTo("\"line1\nline2\"");
        assertThat(CsvBuilder.escapeText("line1\r\nline2")).isEqualTo("\"line1\r\nline2\"");
        assertThat(CsvBuilder.escapeText("=a;b")).isEqualTo("\"'=a;b\"");
        assertThat(CsvBuilder.escapeText("a,b")).as("virgül de tırnaklanır (yerel ayar farkı)").isEqualTo("\"a,b\"");
        assertThat(CsvBuilder.escapeText("Rota A, =HYPERLINK(1)")).isEqualTo("\"Rota A, =HYPERLINK(1)\"");
        assertThat(CsvBuilder.escapeText("Güzergâh İğdır")).isEqualTo("Güzergâh İğdır");
    }

    @Test
    void textCell_objectToString() {
        assertThat(body(new CsvBuilder().text(LocalDate.of(2026, 12, 1)).toBytes())).isEqualTo("2026-12-01\r\n");
    }

    @Test
    void turkishCharacters_areUtf8Encoded() {
        byte[] bytes = new CsvBuilder().text("Şoför").toBytes();
        assertThat(Arrays.copyOfRange(bytes, 3, bytes.length)).containsExactly("Şoför\r\n".getBytes(StandardCharsets.UTF_8));
    }

    // --------------------------------------------------------------------------------------------
    // ReportCsvExporter
    // --------------------------------------------------------------------------------------------

    private final ReportCsvExporter exporter = new ReportCsvExporter();

    @Test
    void exporter_attendance_headerAndRow() {
        AttendanceReportResponse report = new AttendanceReportResponse(LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31), new AttendanceReportResponse.Totals(1, 3, 2, 1, 0, 0.6667),
                List.of(new AttendanceReportResponse.Row(7L, "@Ali", null, List.of("Hat 1", "Hat;2"), 3, 2, 1, 0,
                        0.3333)));
        assertThat(body(exporter.attendance(report))).isEqualTo(
                "Öğrenci ID;Ad Soyad;Okul;Güzergâhlar;Sefer;Bindi;Gelmedi;Kayıt yok;Devamsızlık oranı\r\n"
                        + "7;'@Ali;;\"Hat 1, Hat;2\";3;2;1;0;0,3333\r\n");
    }

    @Test
    void exporter_punctuality_labelsForAllStatusesAndDirections() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        List<PunctualityReportResponse.TripRow> rows = List.of(
                new PunctualityReportResponse.TripRow(1L, day, "H", RouteDirection.MORNING, "Ş", "07:00", "07:10", 10,
                        TripStatus.COMPLETED),
                new PunctualityReportResponse.TripRow(2L, day, "H", RouteDirection.AFTERNOON, "Ş", "16:00", "15:58",
                        -2, TripStatus.IN_PROGRESS),
                new PunctualityReportResponse.TripRow(3L, day, "H", RouteDirection.MORNING, "Ş", null, null, null,
                        TripStatus.PLANNED),
                new PunctualityReportResponse.TripRow(4L, day, "H", RouteDirection.MORNING, null, "07:00", null, null,
                        TripStatus.CANCELLED));
        PunctualityReportResponse report = new PunctualityReportResponse(day, day,
                new PunctualityReportResponse.Summary(4, 2, 1, 1, 1, 1, 4.0), List.of(), List.of(), rows, false);
        assertThat(body(exporter.punctuality(report))).isEqualTo(
                "Sefer ID;Tarih;Güzergâh;Yön;Şoför;Planlanan çıkış;Başlama;Gecikme (dk);Durum\r\n"
                        + "1;2026-12-01;H;Toplama;Ş;07:00;07:10;10;Tamamlandı\r\n"
                        + "2;2026-12-01;H;Dağıtım;Ş;16:00;15:58;-2;Yolda\r\n"
                        + "3;2026-12-01;H;Toplama;Ş;;;;Planlandı\r\n"
                        + "4;2026-12-01;H;Toplama;;07:00;;;İptal edildi\r\n");
    }

    @Test
    void exporter_occupancy_nullsAndOneDecimalAverage() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        OccupancyReportResponse report = new OccupancyReportResponse(day, day, List.of(
                new OccupancyReportResponse.RouteRow(5L, "Hat", RouteDirection.MORNING, 12, 16, 75, 20, 10.25, 14),
                new OccupancyReportResponse.RouteRow(6L, "Boş", RouteDirection.AFTERNOON, 0, null, null, 0, null,
                        null)));
        assertThat(body(exporter.occupancy(report))).isEqualTo(
                "Güzergâh ID;Güzergâh;Yön;Atanan;Kapasite;Doluluk (%);Sefer;Ortalama binen;En çok binen\r\n"
                        + "5;Hat;Toplama;12;16;75;20;10,3;14\r\n"
                        + "6;Boş;Dağıtım;0;;;0;;\r\n");
    }

    @Test
    void exporter_monthly_allMethodLabelsAndAbsentees() {
        MonthlySummaryResponse report = new MonthlySummaryResponse("2026-12",
                new MonthlySummaryResponse.Operations(10, 8, 1, 6, 2, 3.5, 40, 4, 0.9091),
                new MonthlySummaryResponse.Finance(new BigDecimal("2500.50"), new BigDecimal("1000.00"), List.of(
                        new CollectionsReportResponse.MethodAmount(PaymentMethod.CASH, new BigDecimal("400.00")),
                        new CollectionsReportResponse.MethodAmount(PaymentMethod.BANK_TRANSFER,
                                new BigDecimal("300.00")),
                        new CollectionsReportResponse.MethodAmount(PaymentMethod.CARD, new BigDecimal("200.00")),
                        new CollectionsReportResponse.MethodAmount(PaymentMethod.OTHER, new BigDecimal("100.00"))),
                        new BigDecimal("-12.30")),
                List.of(new AttendanceReportResponse.Row(1L, "=Zeki", null, List.of(), 5, 1, 4, 0, 0.8)));
        assertThat(body(exporter.monthlySummary(report))).isEqualTo(String.join("\r\n",
                "Bölüm;Kalem;Değer",
                "Dönem;Ay;2026-12",
                "Operasyon;Toplam sefer;10",
                "Operasyon;Tamamlanan;8",
                "Operasyon;İptal;1",
                "Operasyon;Zamanında;6",
                "Operasyon;Geç;2",
                "Operasyon;Ortalama gecikme (dk);3,5",
                "Operasyon;Bindi;40",
                "Operasyon;Gelmedi;4",
                "Operasyon;Devam oranı;0,9091",
                "Finans;Tahakkuk;2500,50",
                "Finans;Tahsilat;1000,00",
                "Finans;Tahsilat - Nakit;400,00",
                "Finans;Tahsilat - Havale/EFT;300,00",
                "Finans;Tahsilat - Kart;200,00",
                "Finans;Tahsilat - Diğer;100,00",
                "Finans;Toplam alacak;-12,30",
                "En çok devamsızlık;'=Zeki;4") + "\r\n");
    }
}
