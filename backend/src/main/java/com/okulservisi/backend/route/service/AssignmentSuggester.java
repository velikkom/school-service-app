package com.okulservisi.backend.route.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * V24 (2026-12-20, Sprint 7 — docs/API.md §8 "Otomatik atama önerisi"): bir öğrenci için aday güzergâhları
 * puanlayan saf (Spring/JPA bağımsız) sınıf. Veri yükleme {@link AssignmentSuggestionService}'tedir; burası
 * yalnız verilen girdilerle karar verir, böylece birim testiyle doğrudan denenebilir.
 *
 * <p>Kurallar:
 * <ul>
 *   <li>Adres yoksa öneri yok ({@value #NOTE_NO_ADDRESS}) — toplu atama ev durağı için adres ister.</li>
 *   <li>Aday olmayan güzergâhlar: güzergâhın ve öğrencinin okulu dolu ve farklıysa; {@code capacity} biliniyor ve
 *       {@code load >= capacity} ise.</li>
 *   <li>Öğrencinin konumu varsa ve güzergâhta konumlu durak varsa {@link Basis#DISTANCE}: en yakın durağa kuş
 *       uçuşu (haversine) mesafe; {@value #MAX_DISTANCE_METERS} m'den uzaksa aday değil (mahalleye düşülmez).</li>
 *   <li>Aksi halde {@link Basis#NEIGHBORHOOD}: güzergâhta aynı il/ilçe/mahalleden aktif atanmış öğrenci sayısı
 *       (&gt; 0 şart; karşılaştırma büyük/küçük harf ve boşluk duyarsız, tr-TR); ikinci ölçüt aynı il/ilçeden
 *       sayısı. Öğrencinin mahallesi boşsa mahalle eşleşmesi yapılmaz.</li>
 *   <li>Sıralama: DISTANCE adayları mesafeye göre (yakın önce), sonra NEIGHBORHOOD adayları sayıya göre (çok
 *       önce), sonra aynı ilçe sayısı (çok önce); eşitlikte düşük {@code load}, sonra güzergâh adı/kimliği.</li>
 *   <li>{@code best} = ilk aday, {@code alternatives} = sonraki en çok {@value #MAX_ALTERNATIVES} aday.</li>
 * </ul>
 */
public final class AssignmentSuggester {

    public static final double MAX_DISTANCE_METERS = 3000.0;
    public static final int MAX_ALTERNATIVES = 2;

    public static final String NOTE_NO_ADDRESS = "Adres yok";
    public static final String NOTE_NO_ROUTES = "Bu yönde aktif güzergâh yok";
    public static final String NOTE_NO_ELIGIBLE = "Uygun güzergâh yok (okul/kapasite)";
    public static final String NOTE_NO_LOCATION_NO_NEIGHBOR = "Konum yok ve mahallede atanmış öğrenci yok";
    public static final String NOTE_TOO_FAR_NO_NEIGHBOR = "3 km içinde durak yok ve mahallede atanmış öğrenci yok";

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final Locale TR = Locale.forLanguageTag("tr-TR");

    public enum Basis {
        DISTANCE,
        NEIGHBORHOOD
    }

    /** İl/ilçe/mahalle üçlüsü (aktif atanmış bir öğrencinin adresi). */
    public record Area(String city, String district, String neighborhood) {
    }

    /** Öneri istenen öğrenci. {@code latitude}/{@code longitude} ikisi birlikte dolu ya da boş. */
    public record StudentInput(Long studentId, Long schoolId, String city, String district, String neighborhood,
            boolean hasAddress, Double latitude, Double longitude) {

        public boolean hasLocation() {
            return latitude != null && longitude != null;
        }
    }

    /** Güzergâhın konumlu bir durağı. */
    public record StopPoint(String name, double latitude, double longitude) {
    }

    /**
     * Aday güzergâh (o yönde aktif). {@code schoolId} null = okulsuz güzergâh; {@code capacity} null = sefer yok
     * (kapasite bilinmiyor, sınırlanmaz); {@code stops} yalnız konumlu duraklar; {@code assigned} o yön+tarihte bu
     * güzergâhta aktif atanmış öğrencilerin adresleri ({@code load} genelde {@code assigned.size()}).
     */
    public record RouteInput(Long routeId, String routeName, Long schoolId, int load, Integer capacity,
            List<StopPoint> stops, List<Area> assigned) {

        public RouteInput {
            stops = stops == null ? List.of() : List.copyOf(stops);
            assigned = assigned == null ? List.of() : List.copyOf(assigned);
        }
    }

    /**
     * Bir öneri. DISTANCE'ta {@code distanceMeters} (tam sayı, yuvarlanmış) ve {@code nearestStopName} dolu,
     * {@code sameNeighborhoodCount} null; NEIGHBORHOOD'da tersi. {@code sameDistrictCount} yalnız sıralama
     * için (NEIGHBORHOOD'da dolu).
     */
    public record Candidate(Long routeId, String routeName, Basis basis, Integer distanceMeters,
            Integer sameNeighborhoodCount, Integer sameDistrictCount, String nearestStopName, int load,
            Integer capacity) {
    }

    /** {@code best} null ise {@code note} dolu ve {@code alternatives} boştur. */
    public record Result(Candidate best, List<Candidate> alternatives, String note) {
    }

    private AssignmentSuggester() {
    }

    public static Result suggest(StudentInput student, List<RouteInput> routes) {
        if (!student.hasAddress()) {
            return new Result(null, List.of(), NOTE_NO_ADDRESS);
        }
        if (routes == null || routes.isEmpty()) {
            return new Result(null, List.of(), NOTE_NO_ROUTES);
        }
        List<RouteInput> eligible = routes.stream().filter(r -> isEligible(student, r)).toList();
        if (eligible.isEmpty()) {
            return new Result(null, List.of(), NOTE_NO_ELIGIBLE);
        }
        List<Candidate> candidates = new ArrayList<>();
        for (RouteInput route : eligible) {
            Candidate c = score(student, route);
            if (c != null) {
                candidates.add(c);
            }
        }
        if (candidates.isEmpty()) {
            return new Result(null, List.of(),
                    student.hasLocation() ? NOTE_TOO_FAR_NO_NEIGHBOR : NOTE_NO_LOCATION_NO_NEIGHBOR);
        }
        candidates.sort(ORDER);
        List<Candidate> alternatives = candidates.subList(1, Math.min(candidates.size(), 1 + MAX_ALTERNATIVES));
        return new Result(candidates.get(0), List.copyOf(alternatives), null);
    }

    static boolean isEligible(StudentInput student, RouteInput route) {
        if (student.schoolId() != null && route.schoolId() != null && !student.schoolId().equals(route.schoolId())) {
            return false;
        }
        return route.capacity() == null || route.load() < route.capacity();
    }

    /** Güzergâhın adaylığı; aday değilse {@code null}. */
    static Candidate score(StudentInput student, RouteInput route) {
        if (student.hasLocation() && !route.stops().isEmpty()) {
            StopPoint nearest = null;
            double best = Double.MAX_VALUE;
            for (StopPoint stop : route.stops()) {
                double d = haversineMeters(student.latitude(), student.longitude(), stop.latitude(), stop.longitude());
                if (d < best) {
                    best = d;
                    nearest = stop;
                }
            }
            if (best > MAX_DISTANCE_METERS) {
                return null;
            }
            return new Candidate(route.routeId(), route.routeName(), Basis.DISTANCE, (int) Math.round(best), null,
                    null, nearest.name(), route.load(), route.capacity());
        }
        String neighborhood = normalize(student.neighborhood());
        if (neighborhood.isEmpty()) {
            return null;
        }
        String city = normalize(student.city());
        String district = normalize(student.district());
        int sameNeighborhood = 0;
        int sameDistrict = 0;
        for (Area a : route.assigned()) {
            if (city.equals(normalize(a.city())) && district.equals(normalize(a.district()))) {
                sameDistrict++;
                if (neighborhood.equals(normalize(a.neighborhood()))) {
                    sameNeighborhood++;
                }
            }
        }
        if (sameNeighborhood == 0) {
            return null;
        }
        return new Candidate(route.routeId(), route.routeName(), Basis.NEIGHBORHOOD, null, sameNeighborhood,
                sameDistrict, null, route.load(), route.capacity());
    }

    /** DISTANCE önce (yakın önce); NEIGHBORHOOD'da çok komşu, sonra çok aynı ilçe; eşitlikte düşük load. */
    public static final Comparator<Candidate> ORDER = Comparator
            .comparing((Candidate c) -> c.basis() == Basis.DISTANCE ? 0 : 1)
            .thenComparing(c -> c.basis() == Basis.DISTANCE ? c.distanceMeters() : 0)
            .thenComparing(c -> c.basis() == Basis.NEIGHBORHOOD ? -c.sameNeighborhoodCount() : 0)
            .thenComparing(c -> c.basis() == Basis.NEIGHBORHOOD ? -c.sameDistrictCount() : 0)
            .thenComparingInt(Candidate::load)
            .thenComparing(Candidate::routeName, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Candidate::routeId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** İki nokta arası kuş uçuşu mesafe (metre, haversine). */
    public static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(TR);
    }
}
