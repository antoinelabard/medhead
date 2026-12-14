-- Cycle de réservation (AD-5, AD-18).

-- Capacité du dernier import : celle que le réapprovisionnement remet après chaque confirmation.
ALTER TABLE hospital ADD COLUMN initial_beds integer;
UPDATE hospital SET initial_beds = available_beds;
ALTER TABLE hospital
    ALTER COLUMN initial_beds SET NOT NULL,
    ADD CONSTRAINT hospital_initial_beds_check CHECK (initial_beds >= 0);

-- Identifiants CloudEvents des demandes déjà traitées : un doublon ne produit aucune décision.
CREATE TABLE processed_event (
    event_id     uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);

-- La purge supprime les identifiants plus anciens que la rétention du topic des demandes.
CREATE INDEX processed_event_processed_at ON processed_event (processed_at);
