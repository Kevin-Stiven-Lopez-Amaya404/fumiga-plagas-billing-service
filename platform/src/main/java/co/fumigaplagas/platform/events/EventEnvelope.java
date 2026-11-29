package co.fumigaplagas.platform.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Sobre de los eventos (docs/02-domain/domain-events.md): igual al event-envelope de code-sena. */
public record EventEnvelope(UUID id, String type, int version, Instant occurredAt, String source, Map<String, Object> data) {
    public static final String EXCHANGE = "fumiga.events";
}
