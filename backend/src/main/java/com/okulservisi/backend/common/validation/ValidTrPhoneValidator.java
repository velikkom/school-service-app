package com.okulservisi.backend.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class ValidTrPhoneValidator implements ConstraintValidator<ValidTrPhone, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return TrPhone.isValid(value);
    }
}
