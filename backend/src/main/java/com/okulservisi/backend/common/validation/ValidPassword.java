package com.okulservisi.backend.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@link PasswordPolicy} kuralını Bean Validation ile uygular. {@code null} değer geçerli sayılır
 * (zorunluluk ayrıca {@code @NotBlank} ile belirtilir); böylece isteğe bağlı parola alanlarında da
 * kullanılabilir.
 */
@Documented
@Constraint(validatedBy = ValidPasswordValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidPassword {
    String message() default "Şifre güvenlik kurallarını karşılamıyor.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
