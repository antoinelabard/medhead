package com.medhead.recommendation.adapters.out.reference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

/**
 * Emplacement de l'emprise couverte ({@code MEDHEAD_RECOMMENDATION_SERVICE_SERVICE_AREA_FILE}), par défaut
 * {@code contracts/fixtures/bbox.json} embarqué dans le jar.
 *
 * @param serviceAreaFile ressource JSON {@code {minLatitude, maxLatitude, minLongitude, maxLongitude}}
 */
@ConfigurationProperties("medhead.recommendation-service")
public record ServiceAreaProperties(Resource serviceAreaFile) {
}
