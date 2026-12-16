package com.okulservisi.backend.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@link TrPhone} kuralını Bean Validation ile uygular. {@code null}/boş değer geçerli sayılır (zorunluluk
 * ayrıca {@code @NotBlank} ile belirtilir).
 */
@Documented
@Constraint(validatedBy = ValidTrPhoneValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidTrPhone {
    String message() default TrPhone.MESSAGE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
