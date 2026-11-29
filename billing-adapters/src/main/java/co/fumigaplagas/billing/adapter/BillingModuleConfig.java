package co.fumigaplagas.billing.adapter;

import co.fumigaplagas.billing.adapter.out.HttpContractsSource;
import co.fumigaplagas.billing.adapter.out.JdbcInvoiceRepository;
import co.fumigaplagas.billing.application.usecase.Billing;
import co.fumigaplagas.platform.outbox.JdbcOutbox;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/** Wiring del servicio billing. Fechas de negocio en hora de Colombia (RNF-02). */
@Configuration
public class BillingModuleConfig {

    @Bean
    Billing billing(JdbcTemplate jdbc, ObjectMapper json, RestClient.Builder http, @Value("${fumiga.customers.url}") String customersUrl) {
        JdbcOutbox outbox = new JdbcOutbox(jdbc, json, "billing");
        return new Billing(new JdbcInvoiceRepository(jdbc), new HttpContractsSource(http, customersUrl), outbox::record,
                Clock.system(ZoneId.of("America/Bogota")));
    }
}
