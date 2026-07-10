package com.example.oms.controllers;

import com.example.oms.config.OpenApiConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.example.oms.service.OrderService;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.configuration.SpringDocPageableConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Guards against the generated OpenAPI spec silently regressing to documenting
 * {@code Pageable} as a single opaque object parameter instead of flattened
 * {@code page}/{@code size}/{@code sort} query parameters — the root cause of a real bug
 * where Swagger UI's "Try it out" sent {@code sort=["id"]} (a raw JSON array) instead of a
 * value {@code PageableHandlerMethodArgumentResolver} can parse, because there was no
 * top-level {@code sort} parameter for {@code @ParameterObject}/the schema override in
 * {@link OpenApiConfig} to apply to.
 */
@WebMvcTest(OrderController.class)
@Import(OpenApiConfig.class)
@ImportAutoConfiguration({
        SpringDocConfiguration.class,
        SpringDocConfigProperties.class,
        SpringDocPageableConfiguration.class,
        SpringDocWebMvcConfiguration.class,
        MultipleOpenApiSupportConfiguration.class
})
class OpenApiSpecTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @Test
    void sortIsAFlattenedStringParameterNotAnObjectSchemaField() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='sort')]").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='sort')].schema.type")
                        .value("string"))
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='pageable')]").doesNotExist());
    }

    @Test
    void customerIdFilterIsDocumentedAsAnOptionalUuidParameter() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='customerId')].required")
                        .value(false))
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='customerId')].schema.type")
                        .value("string"))
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='customerId')].schema.format")
                        .value("uuid"))
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get.parameters[?(@.name=='customerId')].description")
                        .value("Only return orders belonging to this customer."));
    }
}
