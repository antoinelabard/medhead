package com.medhead.recommendation.application.port;

/**
 * Les distances routières ne peuvent pas être obtenues ; la recommandation se replie sur le vol d'oiseau (AD-8).
 */
public class TravelDistanceUnavailableException extends RuntimeException {

    public TravelDistanceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public TravelDistanceUnavailableException(String message) {
        super(message);
    }
}
