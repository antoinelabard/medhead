# syntax=docker/dockerfile:1.29.0
# Image du service ponctuel kafka-init : outils Kafka + yq pour lire topics.yaml.
FROM mikefarah/yq:4.54.3 AS yq

FROM apache/kafka:4.4.0
COPY --from=yq /usr/bin/yq /usr/local/bin/yq
COPY topics.yaml /etc/medhead/topics.yaml
COPY init-topics.sh /usr/local/bin/init-topics.sh
USER appuser
ENTRYPOINT ["/usr/local/bin/init-topics.sh"]
