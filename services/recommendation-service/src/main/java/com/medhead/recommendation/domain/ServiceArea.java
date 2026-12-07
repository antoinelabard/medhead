package com.medhead.recommendation.domain;

/**
 * Zone couverte par le calcul routier : l'emprise de l'extrait OpenStreetMap servi par {@code routing-service}
 * ({@code contracts/fixtures/bbox.json}, AD-8). Une urgence hors de cette zone est refusée.
 */
public record ServiceArea(double minLatitude, double maxLatitude, double minLongitude, double maxLongitude) {

    public ServiceArea {
        if (!(minLatitude < maxLatitude) || !(minLongitude < maxLongitude)) {
            throw new IllegalArgumentException("Service area bounds are inverted or empty");
        }
        new GeoPoint(minLatitude, minLongitude);
        new GeoPoint(maxLatitude, maxLongitude);
    }

    /** Vrai si la position est dans la zone, bords compris. */
    public boolean contains(GeoPoint point) {
        return point.latitude() >= minLatitude && point.latitude() <= maxLatitude
                && point.longitude() >= minLongitude && point.longitude() <= maxLongitude;
    }
}
