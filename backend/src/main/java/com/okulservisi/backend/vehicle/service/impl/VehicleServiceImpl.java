package com.okulservisi.backend.vehicle.service.impl;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.driver.repository.DriverRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.vehicle.dto.request.VehicleCreateRequest;
import com.okulservisi.backend.vehicle.dto.request.VehicleUpdateRequest;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import com.okulservisi.backend.vehicle.entity.VehicleOwnershipType;
import com.okulservisi.backend.vehicle.mapper.VehicleMapper;
import com.okulservisi.backend.vehicle.repository.VehicleRepository;
import com.okulservisi.backend.vehicle.repository.VehicleSpecifications;
import com.okulservisi.backend.vehicle.service.VehicleService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** docs/API.md "5. Araç" — ADMIN CRUD, plaka normalize (büyük harf, boşluksuz) + unique. */
@Service
@RequiredArgsConstructor
public class VehicleServiceImpl implements VehicleService {

    private final VehicleRepository vehicleRepository;
    private final VehicleMapper vehicleMapper;
    private final DriverRepository driverRepository;
    private final TripRepository tripRepository;

    @Override
    public Page<Vehicle> list(String q, Boolean isActive, Pageable pageable) {
        Specification<Vehicle> spec = Specification.allOf(
                VehicleSpecifications.matchesQuery(q),
                VehicleSpecifications.isActive(isActive));
        return vehicleRepository.findAll(spec, pageable);
    }

    @Override
    public Vehicle getById(Long id) {
        return vehicleRepository.findById(id).orElseThrow(() -> NotFoundException.of("Araç", id));
    }

    @Override
    public Vehicle getActiveVehicleForDriver(Long userId) {
        Driver driver = driverRepository.findByUserId(userId)
                .orElseThrow(() -> NotFoundException.of("Şoför profili", userId));
        Optional<Trip> latestTrip = tripRepository
                .findFirstByDriverIdAndStatusNotOrderByBusinessDateDescIdDesc(driver.getId(), TripStatus.CANCELLED);
        if (latestTrip.isEmpty()) {
            // Sefer yoksa sabit (varsayılan) araca düş — ilk aktif olan.
            return vehicleRepository.findByAssignedDriverIdOrderByIdAsc(driver.getId()).stream()
                    .filter(Vehicle::isActive)
                    .findFirst()
                    .orElseThrow(() -> new NotFoundException(
                            "Bu şoföre şu anda atanmış (iptal edilmemiş) bir sefer/araç bulunamadı."));
        }
        Trip trip = latestTrip.get();
        // NOT: trip.getVehicle() lazy proxy'dir (open-in-view: false); mapper bu nesnenin GERÇEK
        // alanlarına (plate/capacity/...) erişiyor, sadece getId()'ye değil — bu yüzden proxy'yi
        // olduğu gibi döndürmek yerine tam yüklü bir Vehicle'ı repository'den tekrar çekiyoruz
        // (aksi halde controller mapping sırasında LazyInitializationException -> 500 olurdu).
        Long vehicleId = trip.getVehicle().getId();
        return vehicleRepository.findById(vehicleId).orElseThrow(() -> NotFoundException.of("Araç", vehicleId));
    }

    @Override
    @Transactional
    public Vehicle create(VehicleCreateRequest request) {
        String normalizedPlate = normalizePlate(request.plate());
        if (vehicleRepository.existsByPlate(normalizedPlate)) {
            throw new ConflictException("Bu plaka ile zaten bir araç kayıtlı.");
        }
        Vehicle vehicle = new Vehicle();
        vehicle.setPlate(normalizedPlate);
        vehicle.setCapacity(request.capacity());
        vehicle.setModel(request.model());
        vehicle.setActive(true);
        VehicleOwnershipType type = request.ownershipType() == null ? VehicleOwnershipType.COMPANY : request.ownershipType();
        Driver target = request.assignedDriverId() == null ? null : requireAssignableDriver(request.assignedDriverId());
        assertAssignmentRules(null, type, target);
        vehicle.setOwnershipType(type);
        vehicle.setAssignedDriver(target);
        return vehicleRepository.save(vehicle);
    }

    @Override
    @Transactional
    public Vehicle update(Long id, VehicleUpdateRequest request) {
        Vehicle vehicle = getById(id);
        if (request.plate() != null) {
            String normalizedPlate = normalizePlate(request.plate());
            if (!normalizedPlate.equals(vehicle.getPlate()) && vehicleRepository.existsByPlate(normalizedPlate)) {
                throw new ConflictException("Bu plaka ile zaten bir araç kayıtlı.");
            }
            vehicle.setPlate(normalizedPlate);
        }
        if (request.assignedDriverId() != null && Boolean.TRUE.equals(request.removeAssignedDriver())) {
            throw new BadRequestException("assignedDriverId ve removeAssignedDriver birlikte gönderilemez.");
        }
        VehicleOwnershipType type = request.ownershipType() != null ? request.ownershipType() : vehicle.getOwnershipType();
        Driver target = vehicle.getAssignedDriver();
        if (request.assignedDriverId() != null) {
            if (target == null || !target.getId().equals(request.assignedDriverId())) {
                target = requireAssignableDriver(request.assignedDriverId());
            }
        } else if (Boolean.TRUE.equals(request.removeAssignedDriver())) {
            target = null;
        }
        // Kurallar entity değiştirilmeden ÖNCE denetlenir (sorgu öncesi auto-flush ara durumu DB'ye yazmasın).
        assertAssignmentRules(vehicle.getId(), type, target);
        vehicle.setOwnershipType(type);
        vehicle.setAssignedDriver(target);
        vehicleMapper.updateFromRequest(vehicle, request);
        return vehicleRepository.save(vehicle);
    }

    @Override
    public List<Vehicle> listAssignedToDriver(Long driverId) {
        if (!driverRepository.existsById(driverId)) {
            throw NotFoundException.of("Şoför", driverId);
        }
        return vehicleRepository.findByAssignedDriverIdOrderByIdAsc(driverId);
    }

    @Override
    @Transactional
    public List<Vehicle> replaceDriverVehicles(Long driverId, List<Long> vehicleIds) {
        Driver driver = driverRepository.findById(driverId).orElseThrow(() -> NotFoundException.of("Şoför", driverId));
        LinkedHashSet<Long> wanted = new LinkedHashSet<>();
        for (Long id : vehicleIds) {
            if (id == null) {
                throw new BadRequestException("Araç listesi boş (null) değer içeremez.");
            }
            wanted.add(id);
        }
        if (!wanted.isEmpty() && !driver.isActive()) {
            throw new ConflictException("Pasif şoföre araç atanamaz.");
        }
        List<Vehicle> current = vehicleRepository.findByAssignedDriverIdOrderByIdAsc(driverId);
        Set<Long> currentIds = current.stream().map(Vehicle::getId).collect(Collectors.toSet());
        Vehicle rentedOfDriver = current.stream().filter(Vehicle::isRentedWithDriver).findFirst().orElse(null);
        if (rentedOfDriver != null && !currentIds.equals(wanted)) {
            throw new ConflictException("Bu şoför şoförüyle kiralık " + rentedOfDriver.getPlate()
                    + " aracına bağlı; başka araç atanamaz, kaldırma da araç ekranından yapılır.");
        }
        List<Vehicle> targets = new ArrayList<>();
        for (Long id : wanted) {
            Vehicle v = vehicleRepository.findById(id).orElseThrow(() -> NotFoundException.of("Araç", id));
            boolean alreadyMine = currentIds.contains(v.getId());
            if (!v.isActive() && !alreadyMine) {
                throw new ConflictException(v.getPlate() + " pasif; pasif araç şoföre atanamaz.");
            }
            if (v.isRentedWithDriver() && !alreadyMine) {
                throw new ConflictException(v.getPlate()
                        + " şoförüyle kiralık bir araç; şoförü yalnız araç ekranından değiştirilir.");
            }
            targets.add(v);
        }
        for (Vehicle v : current) {
            if (!wanted.contains(v.getId())) {
                v.setAssignedDriver(null);
            }
        }
        for (Vehicle v : targets) {
            v.setAssignedDriver(driver);
        }
        vehicleRepository.flush();
        return vehicleRepository.findByAssignedDriverIdOrderByIdAsc(driverId);
    }

    /**
     * Kiralık (şoförüyle) araçta şoför zorunlu ve o şoförün başka aracı olamaz; şirket aracına, kiralık bir araca
     * bağlı şoför atanamaz. {@code vehicleId} = denetlenen aracın kendisi (yeni kayıtta {@code null}).
     */
    private void assertAssignmentRules(Long vehicleId, VehicleOwnershipType type, Driver target) {
        boolean rented = type == VehicleOwnershipType.RENTED_WITH_DRIVER;
        if (rented && target == null) {
            throw new BadRequestException("Şoförüyle kiralık araçta şoför zorunludur.");
        }
        if (target == null) {
            return;
        }
        List<Vehicle> others = vehicleRepository.findByAssignedDriverIdOrderByIdAsc(target.getId()).stream()
                .filter(v -> !Objects.equals(v.getId(), vehicleId))
                .toList();
        if (rented && !others.isEmpty()) {
            throw new ConflictException("Bu şoför başka araçlara da atanmış ("
                    + others.stream().map(Vehicle::getPlate).collect(Collectors.joining(", "))
                    + "); şoförüyle kiralık aracın şoförü yalnız o araçta çalışır.");
        }
        others.stream().filter(Vehicle::isRentedWithDriver).findFirst().ifPresent(v -> {
            throw new ConflictException("Bu şoför şoförüyle kiralık " + v.getPlate() + " aracına bağlı; başka araca atanamaz.");
        });
    }

    private Driver requireAssignableDriver(Long driverId) {
        Driver driver = driverRepository.findById(driverId).orElseThrow(() -> NotFoundException.of("Şoför", driverId));
        if (!driver.isActive()) {
            throw new ConflictException("Pasif şoför araca atanamaz.");
        }
        return driver;
    }

    private String normalizePlate(String plate) {
        return plate.toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
    }
}
