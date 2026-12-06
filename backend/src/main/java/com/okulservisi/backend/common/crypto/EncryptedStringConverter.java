package com.okulservisi.backend.common.crypto;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/**
 * JPA alan dönüştürücüsü: veritabanına yazarken şifreler, okurken çözer (güvenlik denetimi D-7). Spring
 * Boot, Hibernate'in bean container'ı üzerinden bu bileşeni enjekte eder.
 */
@Component
@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    private final SensitiveDataCipher cipher;

    public EncryptedStringConverter(SensitiveDataCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return attribute == null || attribute.isEmpty() ? attribute : cipher.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return cipher.decrypt(dbData);
    }
}
