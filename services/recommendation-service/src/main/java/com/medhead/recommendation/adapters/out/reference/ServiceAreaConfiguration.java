package com.medhead.recommendation.adapters.out.reference;

import com.medhead.recommendation.domain.ServiceArea;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lit une fois, au démarrage, l'emprise de l'extrait OSRM ({@code contracts/fixtures/bbox.json}, AD-8).
 */
@Configuration(proxyBeanMethods = false)
public class ServiceAreaConfiguration {

    @Bean
    ServiceArea serviceArea(ServiceAreaProperties properties, JsonMapper jsonMapper) {
        var resource = Objects.requireNonNull(properties.serviceAreaFile(),
                "medhead.recommendation-service.service-area-file");
        try (InputStream in = resource.getInputStream()) {
            JsonNode bbox = jsonMapper.readTree(in);
            return new ServiceArea(required(bbox, "minLatitude"), required(bbox, "maxLatitude"),
                    required(bbox, "minLongitude"), required(bbox, "maxLongitude"));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read service area " + resource.getDescription(), e);
        }
    }

    private static double required(JsonNode bbox, String field) {
        JsonNode value = bbox.get(field);
        if (value == null || !value.isNumber()) {
            throw new IllegalStateException("Service area field missing or not a number: " + field);
        }
        return value.asDouble();
    }
}
