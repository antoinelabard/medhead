package com.medhead.recommendation.application.port;

import com.medhead.recommendation.domain.GeoPoint;
import java.util.List;
import java.util.OptionalDouble;

/**
 * Port sortant : distances réellement à parcourir par la route (AD-8), sans connaissance des hôpitaux.
 */
public interface TravelDistancePort {

    /**
     * Distances routières d'un point vers chaque destination.
     *
     * @param origin       point de départ
     * @param destinations destinations, au moins une
     * @return une distance en mètres par destination, dans le même ordre ; vide pour une destination injoignable
     * @throws TravelDistanceUnavailableException si les distances ne peuvent pas être obtenues (service en échec,
     *                                            délai dépassé, réponse invalide)
     */
    List<OptionalDouble> distancesMeters(GeoPoint origin, List<GeoPoint> destinations);
}
