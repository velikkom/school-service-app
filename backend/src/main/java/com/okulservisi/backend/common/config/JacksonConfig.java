package com.okulservisi.backend.common.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * docs/API.md kuralı: "Para JSON'da string olarak taşınır (örn. "1250.00")". Uygulamadaki tüm
 * {@link BigDecimal} alanları para tutarıdır (precision=12, scale=2), bu yüzden global olarak
 * string + 2 ondalık basamak formatında serileştirilir.
 *
 * <p>Spring Boot 4 / Jackson 3: Jackson 2 customizer'ı yerine {@link JsonMapperBuilderCustomizer}.
 */
@Configuration
public class JacksonConfig {

    @Bean
    public JsonMapperBuilderCustomizer bigDecimalAsStringCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule();
            module.addSerializer(BigDecimal.class, new ValueSerializer<BigDecimal>() {
                @Override
                public void serialize(BigDecimal value, JsonGenerator gen, SerializationContext ctxt) {
                    gen.writeString(value.setScale(2, RoundingMode.HALF_UP).toPlainString());
                }
            });
            builder.addModule(module);
        };
    }
}
