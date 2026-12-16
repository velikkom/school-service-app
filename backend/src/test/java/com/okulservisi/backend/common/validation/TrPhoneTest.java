package com.okulservisi.backend.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TrPhoneTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "05321234567|05321234567",
            "0 532 123 45 67|05321234567",
            "+90 532 123 45 67|05321234567",
            "+905321234567|05321234567",
            "00905321234567|05321234567",
            "905321234567|05321234567",
            "5321234567|05321234567",
            "0 (258) 123-45.67|02581234567"})
    void normalizesValidNumbers(String input, String expected) {
        assertThat(TrPhone.isValid(input)).isTrue();
        assertThat(TrPhone.normalize(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0555", "0532 123 45 6", "0532 123 45 678", "+90 0532 123 45 67", "0 032 123 45 67", "abc"})
    void rejectsInvalidNumbers(String input) {
        assertThat(TrPhone.isValid(input)).isFalse();
        assertThatThrownBy(() -> TrPhone.normalize(input)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankIsValidAndStoredAsNull(String input) {
        assertThat(TrPhone.isValid(input)).isTrue();
        assertThat(TrPhone.normalize(input)).isNull();
    }
}
