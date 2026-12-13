package co.fumigaplagas.billing.adapter.out;

import co.fumigaplagas.billing.application.port.out.Ports.ServiceSource;
import co.fumigaplagas.billing.domain.model.Invoice;
import co.fumigaplagas.platform.security.ServiceTokens;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * ADR-004/005: billing lee la orden (operations) y su cliente (customers) por su API publica, con un token de servicio
 * (rol SERVICE): el cobro lo dispara un evento, no hay sesion de usuario. Nunca lee otros esquemas.
 */
public class HttpServiceSource implements ServiceSource {
    private final RestClient operations;
    private final RestClient customers;

    public HttpServiceSource(RestClient.Builder http, ServiceTokens tokens, String operationsUrl, String customersUrl) {
        this.operations = client(http, tokens, operationsUrl);
        this.customers = client(http, tokens, customersUrl);
    }

    private static RestClient client(RestClient.Builder http, ServiceTokens tokens, String url) {
        return http.clone().baseUrl(url)
                .requestInterceptor((req, body, exec) -> { req.getHeaders().set(HttpHeaders.AUTHORIZATION, tokens.bearer()); return exec.execute(req, body); })
                .build();
    }

    @Override
    public Optional<Invoice.Charge> chargeFor(UUID orderId) {
        JsonNode d = get(operations, "/api/v1/orders/{id}", orderId);
        if (d == null || !d.path("priceCop").isNumber()) return Optional.empty();
        JsonNode o = d.path("order");
        if (!"FINALIZED".equals(o.path("status").asText())) return Optional.empty();
        UUID customerId = UUID.fromString(o.path("customerId").asText());
        JsonNode c = get(customers, "/api/v1/customers/{id}", customerId);
        if (c == null) throw new IllegalStateException("Cliente " + customerId + " de la orden " + o.path("code").asText() + " no existe");
        JsonNode customer = c.path("customer");
        JsonNode nit = customer.path("nit");
        return Optional.of(new Invoice.Charge(orderId, o.path("code").asText(), LocalDate.parse(o.path("date").asText()),
                o.path("site").path("siteName").asText(), d.path("priceCop").asLong(), customerId,
                customer.path("legalName").asText(), nit.isObject() ? nit.path("value").asText() : nit.asText(),
                customer.path("kind").asText("COMPANY").toLowerCase(Locale.ROOT), customer.path("chargesVat").asBoolean(true)));
    }

    private static JsonNode get(RestClient client, String path, UUID id) {
        try {
            return client.get().uri(path, id).retrieve().body(JsonNode.class);
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        }
    }
}
