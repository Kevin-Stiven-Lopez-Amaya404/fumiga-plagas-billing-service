package co.fumigaplagas.platform.events;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * ADR-005: publica en RabbitMQ (exchange topic fumiga.events, routing key = tipo) lo que el servicio dejo en su tabla outbox.
 * Entrega "al menos una vez": si se cae entre publicar y marcar, el evento sale de nuevo; los consumidores ignoran duplicados por id.
 * Solo se activa en los servicios que traen spring-boot-starter-amqp y definen fumiga.events.outbox-schema.
 */
@Configuration
@EnableScheduling
@ConditionalOnClass(name = "org.springframework.amqp.rabbit.core.RabbitTemplate")
@ConditionalOnProperty("fumiga.events.outbox-schema")
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 100;

    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final String table;
    private final String source;

    public OutboxRelay(JdbcTemplate jdbc, RabbitTemplate rabbit, TransactionTemplate tx, ObjectMapper json,
                       @Value("${fumiga.events.outbox-schema}") String schema, @Value("${spring.application.name}") String source) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.tx = tx;
        this.json = json;
        this.table = schema + ".outbox";
        this.source = source;
    }

    @Bean
    TopicExchange fumigaEvents() {
        return new TopicExchange(EventEnvelope.EXCHANGE, true, false);
    }

    @Scheduled(fixedDelayString = "${fumiga.events.relay-delay-ms:2000}")
    public void publishPending() {
        try {
            Integer sent;
            do {
                sent = tx.execute(s -> publishBatch());
            } while (sent != null && sent == BATCH);
        } catch (RuntimeException e) {
            log.warn("Outbox: no se pudo publicar, se reintenta en el proximo ciclo: {}", e.getMessage());
        }
    }

    private int publishBatch() {
        // SKIP LOCKED: si hay dos instancias del servicio, no publican la misma fila a la vez.
        List<EventEnvelope> batch = jdbc.query(
                "SELECT id, type, version, occurred_at, payload FROM " + table
                        + " WHERE published_at IS NULL ORDER BY occurred_at LIMIT " + BATCH + " FOR UPDATE SKIP LOCKED",
                (rs, i) -> new EventEnvelope(rs.getObject("id", UUID.class), rs.getString("type"), rs.getInt("version"),
                        rs.getTimestamp("occurred_at").toInstant(), source, read(rs.getString("payload"))));
        if (batch.isEmpty()) return 0;
        rabbit.invoke(ops -> {
            for (EventEnvelope e : batch) {
                ops.send(EventEnvelope.EXCHANGE, e.type(), MessageBuilder.withBody(write(e))
                        .setContentType(MessageProperties.CONTENT_TYPE_JSON).setMessageId(e.id().toString()).build());
            }
            ops.waitForConfirmsOrDie(10_000); // el broker confirmo que los guardo
            return null;
        });
        Timestamp now = new Timestamp(System.currentTimeMillis());
        for (EventEnvelope e : batch) jdbc.update("UPDATE " + table + " SET published_at = ? WHERE id = ?", now, e.id());
        return batch.size();
    }

    private Map<String, Object> read(String payload) {
        try {
            return json.readValue(payload, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Evento con payload invalido", e);
        }
    }

    private byte[] write(EventEnvelope e) {
        try {
            return json.writeValueAsString(e).getBytes(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento " + e.type(), ex);
        }
    }
}
