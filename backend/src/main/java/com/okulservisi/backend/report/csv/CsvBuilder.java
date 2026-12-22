package com.okulservisi.backend.report.csv;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * docs/API.md §31 CSV biçimi (Excel'de doğrudan açılır): UTF-8 BOM, ayraç {@code ;}, ondalık ayırıcı {@code ,},
 * satır sonu CRLF. Metin hücreleri {@code ;}, {@code "}, CR veya LF içeriyorsa tırnaklanır; {@code =}, {@code +},
 * {@code -}, {@code @}, tab veya CR ile başlayan metin hücresinin başına {@code '} eklenir (CSV formül enjeksiyonu).
 *
 * <p>Sayı hücreleri ({@link #number}) sunucunun ürettiği değerlerdir ve {@code '} öneki ALMAZ — aksi halde negatif
 * gecikme ("-3") Excel'de sayı olarak okunmazdı.
 */
public final class CsvBuilder {

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final char SEPARATOR = ';';
    private static final String LINE_END = "\r\n";

    private final StringBuilder out = new StringBuilder();
    private final List<String> current = new ArrayList<>();

    /** Metin hücresi (null → boş). */
    public CsvBuilder text(Object value) {
        current.add(value == null ? "" : escapeText(value.toString()));
        return this;
    }

    /** Sayı hücresi (null → boş); ondalık ayırıcı virgül. */
    public CsvBuilder number(Number value) {
        if (value == null) {
            current.add("");
        } else if (value instanceof BigDecimal decimal) {
            current.add(decimal.toPlainString().replace('.', ','));
        } else {
            current.add(value.toString().replace('.', ','));
        }
        return this;
    }

    /** Ondalık sayı hücresi, sabit {@code scale} basamak (null → boş); ondalık ayırıcı virgül. */
    public CsvBuilder decimal(Double value, int scale) {
        if (value == null) {
            current.add("");
            return this;
        }
        return number(BigDecimal.valueOf(value).setScale(scale, java.math.RoundingMode.HALF_UP));
    }

    /** Başlık satırı (metin hücreleri) yazar. */
    public CsvBuilder header(String... names) {
        for (String name : names) {
            text(name);
        }
        return endRow();
    }

    /** Geçerli satırı CRLF ile bitirir. */
    public CsvBuilder endRow() {
        out.append(String.join(String.valueOf(SEPARATOR), current)).append(LINE_END);
        current.clear();
        return this;
    }

    /** BOM + içerik, UTF-8 bayt dizisi. */
    public byte[] toBytes() {
        if (!current.isEmpty()) {
            endRow();
        }
        byte[] body = out.toString().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(BOM.length + body.length);
        bytes.writeBytes(BOM);
        bytes.writeBytes(body);
        return bytes.toByteArray();
    }

    static String escapeText(String raw) {
        String value = raw;
        if (startsLikeFormula(value)) {
            value = "'" + value;
        }
        // ',' de tırnaklanır: virgül ayraçlı yerel ayarlı bir okuyucu hücreyi bölüp ortadaki parçayı formül sanmasın.
        if (value.indexOf(SEPARATOR) >= 0 || value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            value = '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    /**
     * Formül enjeksiyonu: baştaki boşluklar atlanınca ilk karakter = + - @ (tam genişlikli ＝ ＋ － ＠ dahil) ya da
     * hücre başında TAB/CR/LF ise.
     */
    static boolean startsLikeFormula(String value) {
        if (value.isEmpty()) {
            return false;
        }
        char lead = value.charAt(0);
        if (lead == '\t' || lead == '\r' || lead == '\n') {
            return true;
        }
        int i = 0;
        while (i < value.length() && (Character.isWhitespace(value.charAt(i)) || Character.isSpaceChar(value.charAt(i)))) {
            i++;
        }
        if (i >= value.length()) {
            return false;
        }
        char c = value.charAt(i);
        return c == '=' || c == '+' || c == '-' || c == '@'
                || c == '\uFF1D' || c == '\uFF0B' || c == '\uFF0D' || c == '\uFF20';
    }
}
