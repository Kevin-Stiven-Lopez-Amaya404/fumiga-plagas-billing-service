package co.fumigaplagas.platform.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Patron Outbox (docs/02-domain/domain-events.md): el evento se guarda en la tabla outbox del esquema del modulo,
 * en la MISMA transaccion que el cambio. OutboxRelay (ADR-005) lo publica luego en RabbitMQ.
 */
public class JdbcOutbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String table;

    public JdbcOutbox(JdbcTemplate jdbc, ObjectMapper json, String schema) {
        this.jdbc = jdbc;
        this.json = json;
        this.table = schema + ".outbox";
    }

    public void record(String type, Map<String, Object> data) {
        try {
            jdbc.update("INSERT INTO " + table + " (id, type, version, payload) VALUES (?, ?, 1, ?::jsonb)",
                    UUID.randomUUID(), type, json.writeValueAsString(data));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el evento " + type, e);
        }
    }
}
