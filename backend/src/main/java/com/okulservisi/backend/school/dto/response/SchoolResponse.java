package com.okulservisi.backend.school.dto.response;

/** V23: {@code latitude}/{@code longitude} Double (global BigDecimal serileştiricisi parasal 2 hane biçimler). */
public record SchoolResponse(Long id, String name, String address, String phone, boolean isActive,
        Double latitude, Double longitude) {
}
