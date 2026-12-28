package com.example.starter.common.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
class DatabaseConfiguration {
    /** Property binding passes on an undefined variable as literal text. This lookup fails and names the variable. */
    @Bean
    static BeanFactoryPostProcessor requireDatabaseUrl(Environment environment) {
        return factory -> environment.getRequiredProperty("spring.datasource.url");
    }
}
