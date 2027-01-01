-- Index partiel des lignes relayées de l'outbox, parcouru par la purge des plus anciennement relayées aux plus
-- récentes : un lot s'arrête à sa taille, sans parcourir les lignes récentes ni les non relayées (AD-6, F12).

CREATE INDEX outbox_published ON outbox (published_at, sequence) WHERE published_at IS NOT NULL;
