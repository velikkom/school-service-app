package com.okulservisi.backend.route.service;

import com.okulservisi.backend.route.dto.response.AssignmentSuggestionOption;
import com.okulservisi.backend.route.dto.response.AssignmentSuggestionRow;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.entity.StudentRouteAssignment;
import com.okulservisi.backend.route.repository.RouteRepository;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.route.service.AssignmentSuggester.Area;
import com.okulservisi.backend.route.service.AssignmentSuggester.Candidate;
import com.okulservisi.backend.route.service.AssignmentSuggester.Result;
import com.okulservisi.backend.route.service.AssignmentSuggester.RouteInput;
import com.okulservisi.backend.route.service.AssignmentSuggester.StopPoint;
import com.okulservisi.backend.route.service.AssignmentSuggester.StudentInput;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.trip.repository.TripRepository;
import java.math.BigDecimal;
import java.text.Collator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * V24 (2026-12-20, Sprint 7 — docs/API.md §8 "Otomatik atama önerisi"): o yön+tarihte ataması olmayan aktif
 * öğrencilere güzergâh önerir. Yalnız okur; atama yöneticinin onayıyla {@code POST /api/assignments/bulk} ile
 * yapılır. Veri birkaç sorguda yüklenir (öğrenciler, aktif güzergâhlar, aktif atamalar, konumlu duraklar, son
 * sefer kapasiteleri); puanlama {@link AssignmentSuggester}'dadır.
 */
@Service
@RequiredArgsConstructor
public class AssignmentSuggestionService {

    private final com.okulservisi.backend.student.repository.StudentRepository studentRepository;
    private final RouteRepository routeRepository;
    private final StudentRouteAssignmentRepository assignmentRepository;
    private final StopRepository stopRepository;
    private final TripRepository tripRepository;

    @Transactional(readOnly = true)
    public List<AssignmentSuggestionRow> suggestions(RouteDirection direction, LocalDate date) {
        List<Route> routes = routeRepository.findByActiveTrueAndDirectionOrderByNameAsc(direction);
        List<StudentRouteAssignment> active = assignmentRepository.findActiveWithStudentByDirectionOnDate(direction, date);

        Set<Long> assignedStudentIds = new HashSet<>();
        Map<Long, List<Area>> assignedByRoute = new HashMap<>();
        for (StudentRouteAssignment a : active) {
            Student s = a.getStudent();
            assignedStudentIds.add(s.getId());
            assignedByRoute.computeIfAbsent(a.getRoute().getId(), k -> new ArrayList<>())
                    .add(new Area(s.getCity(), s.getDistrict(), s.getNeighborhood()));
        }

        List<RouteInput> inputs = buildRouteInputs(routes, assignedByRoute);

        Collator tr = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
        tr.setStrength(Collator.PRIMARY);
        Comparator<String> text = Comparator.nullsLast((a, b) -> tr.compare(a.trim(), b.trim()));
        List<Student> students = studentRepository.findByActiveTrue().stream()
                .filter(s -> !assignedStudentIds.contains(s.getId()))
                .sorted(Comparator.comparing(Student::getCity, text)
                        .thenComparing(Student::getDistrict, text)
                        .thenComparing(Student::getNeighborhood, text)
                        .thenComparing(Student::getFullName, text))
                .toList();

        List<AssignmentSuggestionRow> withBest = new ArrayList<>();
        List<AssignmentSuggestionRow> withoutBest = new ArrayList<>();
        for (Student s : students) {
            AssignmentSuggestionRow row = toRow(s, AssignmentSuggester.suggest(toInput(s), inputs));
            (row.best() != null ? withBest : withoutBest).add(row);
        }
        withBest.addAll(withoutBest);
        return withBest;
    }

    private List<RouteInput> buildRouteInputs(List<Route> routes, Map<Long, List<Area>> assignedByRoute) {
        if (routes.isEmpty()) {
            return List.of();
        }
        List<Long> routeIds = routes.stream().map(Route::getId).toList();
        Map<Long, List<StopPoint>> stopsByRoute = new HashMap<>();
        for (Stop stop : stopRepository.findLocatedByRouteIds(routeIds)) {
            stopsByRoute.computeIfAbsent(stop.getRoute().getId(), k -> new ArrayList<>())
                    .add(new StopPoint(stop.getName(), stop.getLatitude().doubleValue(), stop.getLongitude().doubleValue()));
        }
        Map<Long, Integer> capacityByRoute = new HashMap<>();
        for (Object[] row : tripRepository.findLatestVehicleCapacityByRouteIds(routeIds)) {
            // Aynı gün+aynı kimlik olamaz; yine de birden çok satır gelirse ilki kalır.
            capacityByRoute.putIfAbsent((Long) row[0], ((Number) row[1]).intValue());
        }
        List<RouteInput> inputs = new ArrayList<>(routes.size());
        for (Route r : routes) {
            List<Area> assigned = assignedByRoute.getOrDefault(r.getId(), List.of());
            inputs.add(new RouteInput(r.getId(), r.getName(), r.getSchool() == null ? null : r.getSchool().getId(),
                    assigned.size(), capacityByRoute.get(r.getId()), stopsByRoute.get(r.getId()), assigned));
        }
        return inputs;
    }

    private static StudentInput toInput(Student s) {
        return new StudentInput(s.getId(), s.getSchool() == null ? null : s.getSchool().getId(), s.getCity(),
                s.getDistrict(), s.getNeighborhood(), HomeStopService.hasAddress(s), toDouble(s.getLatitude()),
                toDouble(s.getLongitude()));
    }

    private static AssignmentSuggestionRow toRow(Student s, Result result) {
        String school = s.getSchool() != null ? s.getSchool().getName() : s.getSchoolName();
        return new AssignmentSuggestionRow(s.getId(), s.getFullName(), s.getSchool() == null ? null : s.getSchool().getId(),
                school, s.getDistrict(), s.getNeighborhood(), HomeStopService.hasAddress(s), s.hasLocation(),
                toOption(result.best()), result.alternatives().stream().map(AssignmentSuggestionService::toOption).toList(),
                result.note());
    }

    private static AssignmentSuggestionOption toOption(Candidate c) {
        if (c == null) {
            return null;
        }
        return new AssignmentSuggestionOption(c.routeId(), c.routeName(), c.basis().name(), c.distanceMeters(),
                c.sameNeighborhoodCount(), c.nearestStopName(), c.load(), c.capacity());
    }

    private static Double toDouble(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }
}
