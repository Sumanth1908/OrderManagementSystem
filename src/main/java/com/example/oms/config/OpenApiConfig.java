package com.example.oms.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Objects;

/** Metadata shown on the Swagger UI / OpenAPI spec at {@code /swagger-ui.html} and {@code /v3/api-docs}. */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI orderManagementOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Order Management System API")
                        .version("v1")
                        .description("REST API for creating, tracking, and managing customer orders."));
    }

    /**
     * springdoc documents {@code Pageable}'s {@code sort} parameter as an array of strings
     * (correct per OpenAPI, since a client can repeat {@code sort=} for multiple keys), but
     * Swagger UI's array-input widget serializes that as a raw JSON array
     * (e.g. {@code ["id"]}) instead of the {@code property,direction} format
     * {@code PageableHandlerMethodArgumentResolver} actually parses — producing exactly the
     * "No property '[\"id\"]' found" 400 this fixes. Overriding the schema to a plain string
     * makes Swagger UI render an ordinary text box instead, so "Try it out" sends a value
     * Spring can parse (e.g. {@code id,asc}).
     */
    @Bean
    public GlobalOpenApiCustomizer sortParameterAsPlainString() {
        return openApi -> openApi.getPaths().values().stream()
                .flatMap(pathItem -> pathItem.readOperations().stream())
                .map(Operation::getParameters)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(parameter -> "sort".equals(parameter.getName()))
                .forEach(parameter -> parameter.setSchema(new StringSchema()
                        .example("createdAt,desc")
                        .description("Sort as property,direction (e.g. id,asc). Repeat the sort "
                                + "parameter for multiple sort keys.")));
    }
}
