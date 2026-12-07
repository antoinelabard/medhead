-- Registre des hôpitaux (AD-1, AD-13) et outbox de publication fiable (AD-6).

CREATE TABLE hospital (
    id               uuid             PRIMARY KEY,
    code             text             NOT NULL UNIQUE,
    name             text             NOT NULL CHECK (name <> ''),
    latitude         double precision NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude        double precision NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    available_beds   integer          NOT NULL CHECK (available_beds >= 0),
    -- Versions des états publiés (AD-4) : une par topic d'état, strictement croissantes.
    profile_version  bigint           NOT NULL CHECK (profile_version >= 1),
    capacity_version bigint           NOT NULL CHECK (capacity_version >= 1)
);

CREATE TABLE hospital_specialty (
    hospital_id    uuid NOT NULL REFERENCES hospital (id) ON DELETE CASCADE,
    specialty_code text NOT NULL,
    PRIMARY KEY (hospital_id, specialty_code)
);

CREATE TABLE outbox (
    sequence     bigserial   PRIMARY KEY,
    event_id     uuid        NOT NULL UNIQUE,
    topic        text        NOT NULL,
    message_key  text        NOT NULL,
    payload      jsonb,
    created_at   timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz
);

-- Le relais lit les lignes non publiées dans l'ordre de séquence.
CREATE INDEX outbox_unpublished ON outbox (sequence) WHERE published_at IS NULL;
