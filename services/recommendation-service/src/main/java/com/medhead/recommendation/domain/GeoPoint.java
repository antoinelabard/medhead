package com.medhead.recommendation.domain;

/**
 * Position WGS84 en degrés décimaux.
 *
 * @param latitude  entre -90 et 90
 * @param longitude entre -180 et 180
 */
public record GeoPoint(double latitude, double longitude) {

    /** Rayon terrestre moyen (IUGG), en mètres. */
    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    public GeoPoint {
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new IllegalArgumentException("Coordinates out of WGS84 range");
        }
    }

    /**
     * Distance à vol d'oiseau (formule de haversine).
     *
     * @param other autre position
     * @return distance en mètres
     */
    public double distanceMetersTo(GeoPoint other) {
        double lat1 = Math.toRadians(latitude);
        double lat2 = Math.toRadians(other.latitude);
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(other.longitude - longitude);
        double a = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
