package com.okulservisi.backend.route.service;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.route.dto.request.AssignmentBulkRemoveRequest;
import com.okulservisi.backend.route.dto.request.AssignmentBulkRequest;
import com.okulservisi.backend.route.dto.response.AssignmentBoardRow;
import com.okulservisi.backend.route.dto.response.AssignmentBulkResponse;
import com.okulservisi.backend.route.dto.response.AssignmentBulkResponse.Skipped;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.entity.StudentRouteAssignment;
import com.okulservisi.backend.route.repository.RouteRepository;
import com.okulservisi.backend.route.repository.StopChangeRequestRepository;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.student.repository.StudentRepository;
import java.text.Collator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 2026-12-14 (docs/API.md §8 "Atama panosu"): yönetici tüm aktif öğrencileri adresleriyle, mahalleye göre
 * yan yana görür, çoklu seçip bir güzergâha atar ya da servisten çıkarır. Sabah ve akşam ayrı yönetilir
 * (bir çocuk sabah ve akşam farklı servislerde olabilir). Atama her zaman öğrencinin ev durağıyla yapılır
 * ({@link HomeStopService}). Toplu işlem kısmi başarılı olabilir: uygun olmayan öğrenci gerekçesiyle atlanır.
 */
@Service
@RequiredArgsConstructor
public class AssignmentBoardService {

    private static final Long NO_EXCLUSION = 0L;

    private final StudentRepository studentRepository;
    private final RouteRepository routeRepository;
    private final StudentRouteAssignmentRepository assignmentRepository;
    private final StopChangeRequestRepository stopChangeRequestRepository;
    private final HomeStopService homeStopService;

    @Transactional(readOnly = true)
    public List<AssignmentBoardRow> board(RouteDirection direction, LocalDate date) {
        Map<Long, StudentRouteAssignment> active = assignmentRepository.findActiveByDirectionOnDate(direction, date)
                .stream().collect(Collectors.toMap(a -> a.getStudent().getId(), Function.identity(), (a, b) -> a));
        Collator tr = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
        tr.setStrength(Collator.PRIMARY);
        Comparator<String> text = Comparator.nullsLast((a, b) -> tr.compare(a.trim(), b.trim()));
        return studentRepository.findByActiveTrue().stream()
                .sorted(Comparator.comparing((Student s) -> !HomeStopService.hasAddress(s))
                        .thenComparing(Student::getCity, text)
                        .thenComparing(Student::getDistrict, text)
                        .thenComparing(Student::getNeighborhood, text)
                        .thenComparing(Student::getAddressLine, text)
                        .thenComparing(Student::getFullName, text))
                .map(s -> toRow(s, active.get(s.getId())))
                .toList();
    }

    private AssignmentBoardRow toRow(Student s, StudentRouteAssignment a) {
        String school = s.getSchool() != null ? s.getSchool().getName() : s.getSchoolName();
        return new AssignmentBoardRow(s.getId(), s.getFullName(), school, s.getGrade(), s.getCity(), s.getDistrict(),
                s.getNeighborhood(), s.getAddressLine(), HomeStopService.hasAddress(s), s.hasLocation(),
                a == null ? null : a.getId(),
                a == null ? null : a.getRoute().getId(),
                a == null ? null : a.getRoute().getName(),
                a == null ? null : a.getStop().getId(),
                a == null ? null : a.getStop().getName(),
                a == null ? null : a.getValidFrom(),
                a == null ? null : a.getValidTo());
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public AssignmentBulkResponse assign(AssignmentBulkRequest request) {
        Route route = routeRepository.findById(request.routeId())
                .orElseThrow(() -> new BadRequestException("Belirtilen routeId'ye sahip güzergâh bulunamadı."));
        if (!route.isActive()) {
            throw new BadRequestException("Pasif bir güzergâha atama yapılamaz.");
        }
        RouteDirection direction = route.getDirection();
        LocalDate from = request.validFrom();
        List<Long> done = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();

        for (Long studentId : new LinkedHashSet<>(request.studentIds())) {
            Student student = studentRepository.findById(studentId).orElse(null);
            if (student == null || !student.isActive()) {
                skipped.add(new Skipped(studentId, student == null ? null : student.getFullName(), "Öğrenci bulunamadı ya da pasif."));
                continue;
            }
            if (!HomeStopService.hasAddress(student)) {
                skipped.add(new Skipped(studentId, student.getFullName(), "Adresi yok; ev durağı oluşturulamaz."));
                continue;
            }
            List<StudentRouteAssignment> current = assignmentRepository.findActiveForStudentOnDate(studentId, direction, from);
            if (current.size() > 1) {
                skipped.add(new Skipped(studentId, student.getFullName(), "Bu yönde birden fazla aktif ataması var; önce düzeltin."));
                continue;
            }
            StudentRouteAssignment existing = current.isEmpty() ? null : current.get(0);
            if (existing != null && existing.getRoute().getId().equals(route.getId())) {
                skipped.add(new Skipped(studentId, student.getFullName(), "Zaten bu güzergâhta."));
                continue;
            }
            LocalDate to = existing == null ? null : existing.getValidTo();
            if (!assignmentRepository.findOverlapping(studentId, direction, from, to,
                    existing == null ? NO_EXCLUSION : existing.getId()).isEmpty()) {
                skipped.add(new Skipped(studentId, student.getFullName(),
                        "Bu tarihten sonra başlayan başka bir ataması var (çakışma)."));
                continue;
            }

            Stop home = homeStopService.resolveHomeStop(route, student);
            if (existing != null && !existing.getValidFrom().isBefore(from)) {
                // Aynı gün başlayan atama: güzergâhı yerinde değiştir.
                Stop previous = existing.getStop();
                existing.setRoute(route);
                existing.setStop(home);
                assignmentRepository.saveAndFlush(existing);
                homeStopService.releaseIfOrphan(previous);
            } else {
                if (existing != null) {
                    existing.setValidTo(from.minusDays(1));
                    assignmentRepository.saveAndFlush(existing);
                }
                StudentRouteAssignment assignment = new StudentRouteAssignment();
                assignment.setStudent(student);
                assignment.setRoute(route);
                assignment.setStop(home);
                assignment.setDirection(direction);
                assignment.setValidFrom(from);
                assignment.setValidTo(to);
                assignmentRepository.saveAndFlush(assignment);
            }
            done.add(studentId);
        }
        return new AssignmentBulkResponse(done, skipped);
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public AssignmentBulkResponse remove(AssignmentBulkRemoveRequest request) {
        LocalDate date = request.date();
        List<Long> done = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        for (Long studentId : new LinkedHashSet<>(request.studentIds())) {
            List<StudentRouteAssignment> current =
                    assignmentRepository.findActiveForStudentOnDate(studentId, request.direction(), date);
            if (current.isEmpty()) {
                String name = studentRepository.findById(studentId).map(Student::getFullName).orElse(null);
                skipped.add(new Skipped(studentId, name, "Bu yönde bu tarihte servisi yok."));
                continue;
            }
            boolean blocked = false;
            for (StudentRouteAssignment a : current) {
                Stop stop = a.getStop();
                if (a.getValidFrom().isBefore(date)) {
                    a.setValidTo(date.minusDays(1));
                    assignmentRepository.saveAndFlush(a);
                } else if (stopChangeRequestRepository.existsByResultingAssignmentId(a.getId())) {
                    skipped.add(new Skipped(studentId, a.getStudent().getFullName(),
                            "Atama bir durak değişikliği talebine bağlı; Öğrenci Atamaları'ndan bitiş tarihi girin."));
                    blocked = true;
                } else {
                    assignmentRepository.delete(a);
                    assignmentRepository.flush();
                    homeStopService.releaseIfOrphan(stop);
                }
            }
            if (!blocked) {
                done.add(studentId);
            }
        }
        return new AssignmentBulkResponse(done, skipped);
    }
}
