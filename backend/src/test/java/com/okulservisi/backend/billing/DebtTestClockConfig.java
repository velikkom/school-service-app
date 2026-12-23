package com.okulservisi.backend.billing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * §32 testleri ({@link AbstractDebtIntegrationTest}) için ayarlanabilir saat. Ayrı (iç içe olmayan) sınıf: Spring
 * Framework 7.1'de iç içe {@code @Configuration} sınıfları varsayılan yapılandırma sayılacağı için.
 */
@TestConfiguration(proxyBeanMethods = false)
public class DebtTestClockConfig {

    @Bean
    @Primary
    AbstractDebtIntegrationTest.MutableClock mutableTestClock() {
        return new AbstractDebtIntegrationTest.MutableClock();
    }
}
