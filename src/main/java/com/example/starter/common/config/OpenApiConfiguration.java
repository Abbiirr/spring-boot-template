package com.example.starter.common.config;

import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {
    @Bean
    OpenAPI apiDocs(@Value("${app.auth.enabled}") boolean secured,
                    @Value("${spring.application.name}") String name) {
        OpenAPI api = new OpenAPI().info(new Info().title(name).version("v1"));
        if (secured) {
            api.components(new Components().addSecuritySchemes("bearerAuth",
                    new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                    .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
        }
        return api;
    }
}
