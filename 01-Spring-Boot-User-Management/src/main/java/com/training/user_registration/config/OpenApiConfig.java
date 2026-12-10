package com.training.user_registration.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(info = @Info(
        title = "User Registration API",
        version = "1.0",
        description = "Spring Boot User Registration and CRUD REST API with MongoDB"
))
public class OpenApiConfig {
}
