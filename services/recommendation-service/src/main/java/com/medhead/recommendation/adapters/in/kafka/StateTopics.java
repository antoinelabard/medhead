package com.medhead.recommendation.adapters.in.kafka;

import java.util.List;

/**
 * Topics d'état consommés par la copie locale (AD-3, AD-4).
 */
final class StateTopics {

    static final String PROFILE = "medhead.hospitals.hospital-profile-changed.v1";
    static final String CAPACITY = "medhead.beds.hospital-capacity-changed.v1";
    static final List<String> ALL = List.of(PROFILE, CAPACITY);

    private StateTopics() {
    }
}
