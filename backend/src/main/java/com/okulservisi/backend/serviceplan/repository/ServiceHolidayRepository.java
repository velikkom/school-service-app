package com.okulservisi.backend.serviceplan.repository;

import com.okulservisi.backend.serviceplan.entity.ServiceHoliday;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceHolidayRepository extends JpaRepository<ServiceHoliday, Long> {

    List<ServiceHoliday> findByDateBetweenOrderByDateAsc(LocalDate from, LocalDate to);
}
