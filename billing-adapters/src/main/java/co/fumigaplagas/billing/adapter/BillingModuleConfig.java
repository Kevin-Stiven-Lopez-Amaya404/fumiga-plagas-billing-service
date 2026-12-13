package co.fumigaplagas.billing.adapter;

import co.fumigaplagas.billing.adapter.in.events.OrderEventsListener;
import co.fumigaplagas.billing.adapter.out.HttpServiceSource;
import co.fumigaplagas.billing.adapter.out.JdbcInvoiceRepository;
import co.fumigaplagas.billing.application.usecase.Billing;
import co.fumigaplagas.platform.events.EventEnvelope;
import co.fumigaplagas.platform.outbox.JdbcOutbox;
import co.fumigaplagas.platform.security.ServiceTokens;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** Wiring del servicio billing. Fechas de negocio en hora de Colombia (RNF-02). */
@Configuration
public class BillingModuleConfig {

    @Bean
    Billing billing(JdbcTemplate jdbc, ObjectMapper json, RestClient.Builder http, @Value("${fumiga.jwt.secret}") String secret,
                    @Value("${fumiga.operations.url}") String operationsUrl, @Value("${fumiga.customers.url}") String customersUrl) {
        JdbcOutbox outbox = new JdbcOutbox(jdbc, json, "billing");
        return new Billing(new JdbcInvoiceRepository(jdbc),
                new HttpServiceSource(http, new ServiceTokens(secret, "billing-service"), operationsUrl, customersUrl),
                outbox::record, Clock.system(ZoneId.of("America/Bogota")));
    }

    // ---------- Cobro por servicio: cola de eventos de la orden con su cola de mensajes muertos ----------
    @Bean
    Declarables orderEventsQueues() {
        Queue queue = QueueBuilder.durable(OrderEventsListener.QUEUE)
                .deadLetterExchange("").deadLetterRoutingKey(OrderEventsListener.DLQ).build();
        TopicExchange exchange = new TopicExchange(EventEnvelope.EXCHANGE, true, false);
        Binding finalized = BindingBuilder.bind(queue).to(exchange).with("operations.order.finalized");
        Binding priced = BindingBuilder.bind(queue).to(exchange).with("operations.order.priced");
        return new Declarables(queue, QueueBuilder.durable(OrderEventsListener.DLQ).build(), finalized, priced);
    }

    @Bean
    OrderEventsListener orderEventsListener(Billing billing, TransactionTemplate tx, ObjectMapper json) {
        return new OrderEventsListener(billing, tx, json);
    }
}
