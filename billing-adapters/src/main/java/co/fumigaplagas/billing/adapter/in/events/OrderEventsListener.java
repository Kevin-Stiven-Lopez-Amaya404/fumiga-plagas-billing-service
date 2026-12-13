package co.fumigaplagas.billing.adapter.in.events;

import co.fumigaplagas.billing.application.usecase.Billing;
import co.fumigaplagas.platform.events.EventEnvelope;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cobro por servicio: operations.order.finalized y operations.order.priced emiten la cuenta de cobro de la orden.
 * Idempotente por orden (order_id UNIQUE). Si falla (p. ej. customers caido), Spring reintenta y luego va a la .dlq.
 */
public class OrderEventsListener {
    public static final String QUEUE = "billing.order-events";
    public static final String DLQ = QUEUE + ".dlq";
    private static final Logger log = LoggerFactory.getLogger(OrderEventsListener.class);

    private final Billing billing;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public OrderEventsListener(Billing billing, TransactionTemplate tx, ObjectMapper json) {
        this.billing = billing;
        this.tx = tx;
        this.json = json;
    }

    @RabbitListener(queues = QUEUE)
    public void on(Message message) throws IOException {
        EventEnvelope event = json.readValue(message.getBody(), EventEnvelope.class);
        UUID orderId = UUID.fromString(String.valueOf(event.data().get("orderId")));
        tx.execute(s -> billing.onOrderEvent(orderId)).ifPresent(inv ->
                log.info("Cuenta de cobro {} emitida para la orden {} ({})", inv.number(), inv.orderCode(), orderId));
    }
}
