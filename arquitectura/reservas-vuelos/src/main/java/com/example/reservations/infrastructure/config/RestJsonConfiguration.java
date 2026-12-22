package com.example.reservations.infrastructure.config;

import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class RestJsonConfiguration {
    @Bean Jackson2ObjectMapperBuilderCustomizer strictApiStrings() {
        return builder -> builder.postConfigurer(mapper -> {
            // Los IDs del contrato son cadenas: no convertir números/booleanos silenciosamente.
            var strings = mapper.coercionConfigFor(LogicalType.Textual);
            strings.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
            strings.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
            strings.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        });
    }
}
